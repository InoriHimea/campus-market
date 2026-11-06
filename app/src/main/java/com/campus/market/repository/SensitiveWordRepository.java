package com.campus.market.repository;

import com.campus.market.domain.SensitiveWord;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SensitiveWordRepository extends JpaRepository<SensitiveWord, Long> {
    List<SensitiveWord> findByEnabledTrueOrderByIdAsc();
    List<SensitiveWord> findAllByOrderByIdAsc();
    boolean existsByWordIgnoreCaseAndIdNot(String word, Long id);
}
