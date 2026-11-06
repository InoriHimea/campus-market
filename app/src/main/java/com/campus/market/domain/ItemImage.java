package com.campus.market.domain;

import jakarta.persistence.*;

@Entity
@Table(name = "item_images")
public class ItemImage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "item_id")
    private Item item;

    @Column(name = "file_name", nullable = false, length = 80)
    private String fileName;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    public ItemImage() {}

    public ItemImage(Item item, String fileName, int sortOrder) {
        this.item = item;
        this.fileName = fileName;
        this.sortOrder = sortOrder;
    }

    public Long getId() { return id; }
    public Item getItem() { return item; }
    public String getFileName() { return fileName; }
    public int getSortOrder() { return sortOrder; }
}
