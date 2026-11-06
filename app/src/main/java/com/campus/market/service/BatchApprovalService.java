package com.campus.market.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** No encompassing transaction: each approval and its audit commit or roll back together. */
@Service
public class BatchApprovalService {
    public record Failure(Long id, String reason) {}
    public record Result(int ok, List<Failure> failed, List<Long> succeeded) {}

    public static class InvalidBatchException extends IllegalArgumentException {
        public InvalidBatchException() { super("请选择 1 至 50 个不重复且非空的商品 ID"); }
    }

    private final AdminOperationService operations;
    private final TransactionTemplate perItem;

    public BatchApprovalService(AdminOperationService operations, PlatformTransactionManager transactions) {
        this.operations = operations;
        this.perItem = new TransactionTemplate(transactions);
        this.perItem.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public Result approve(Long operatorId, List<Long> ids) {
        // Validate the entire request before opening the first write transaction.
        if (ids == null || ids.isEmpty() || ids.size() > 50 || ids.stream().anyMatch(java.util.Objects::isNull)
                || new HashSet<>(ids).size() != ids.size()) {
            throw new InvalidBatchException();
        }
        List<Long> succeeded = new ArrayList<>(ids.size());
        List<Failure> failed = new ArrayList<>();
        for (Long id : ids) {
            try {
                perItem.executeWithoutResult(status -> {
                    try {
                        operations.approveItem(operatorId, id);
                    } catch (ItemService.ItemNotFoundException e) {
                        throw new BusinessException("商品不存在或不可见");
                    }
                });
                succeeded.add(id);
            } catch (BusinessException e) {
                // BusinessException messages are the application's user-facing domain errors.
                failed.add(new Failure(id, e.getMessage()));
            } catch (DataIntegrityViolationException e) {
                failed.add(new Failure(id, "商品数据冲突，未能审核通过"));
            }
        }
        return new Result(succeeded.size(), failed, succeeded);
    }
}
