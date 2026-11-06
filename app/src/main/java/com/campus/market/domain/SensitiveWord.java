package com.campus.market.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "sensitive_words")
public class SensitiveWord {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, length = 100, unique = true)
    private String word;
    @Column(nullable = false, length = 10)
    private String strategy;
    @Column(nullable = false)
    private boolean enabled = true;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    public Long getId() { return id; }
    public String getWord() { return word; }
    public String getStrategy() { return strategy; }
    public boolean isEnabled() { return enabled; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setWord(String word) { this.word = word; }
    public void setStrategy(String strategy) { this.strategy = strategy; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
}
