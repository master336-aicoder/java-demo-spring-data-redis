package com.example.redisdemo.entity;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 演示对象序列化：存入 Redis 后能完整还原类型与字段。
 * 注意：虽然用 JSON 序列化不强制 implements Serializable，
 * 但保留它可兼容其他序列化方式，是良好实践。
 */
public class User implements Serializable {

    private Long id;
    private String name;
    private Integer age;
    private LocalDateTime createdAt;

    public User() {
    }

    public User(Long id, String name, Integer age) {
        this.id = id;
        this.name = name;
        this.age = age;
        this.createdAt = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public Integer getAge() { return age; }
    public void setAge(Integer age) { this.age = age; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    @Override
    public String toString() {
        return "User{id=" + id + ", name='" + name + "', age=" + age + ", createdAt=" + createdAt + "}";
    }
}
