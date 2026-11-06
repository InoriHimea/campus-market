package com.campus.market.service;

import com.campus.market.integration.ContentReviewer.Hit;
import java.util.List;

public class ContentBlockedException extends RuntimeException {
    private final List<Hit> hits;
    public ContentBlockedException(List<Hit> hits) {
        super("内容命中禁止规则，请修改后重试");
        this.hits = List.copyOf(hits);
    }
    public List<Hit> getHits() { return hits; }
}
