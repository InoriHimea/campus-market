package com.campus.market.repository;

import com.campus.market.domain.Comment;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CommentRepository extends JpaRepository<Comment, Long> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Comment c where c.id = :id")
    java.util.Optional<Comment> lockById(@Param("id") Long id);

    List<Comment> findByItemIdOrderByCreatedAtAsc(Long itemId);
}
