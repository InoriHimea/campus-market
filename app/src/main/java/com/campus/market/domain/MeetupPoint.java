package com.campus.market.domain;

import jakarta.persistence.*;

/** 校内面交点。只停用不删除：历史订单保存了名称快照，但统计与外键仍指向这一行。 */
@Entity
@Table(name = "meetup_points")
public class MeetupPoint {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 40)
    private String name;

    @Column(nullable = false)
    private boolean enabled = true;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    protected MeetupPoint() {}

    public MeetupPoint(String name, int sortOrder) {
        this.name = name;
        this.sortOrder = sortOrder;
    }

    public Long getId() { return id; }
    public String getName() { return name; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public int getSortOrder() { return sortOrder; }
}
