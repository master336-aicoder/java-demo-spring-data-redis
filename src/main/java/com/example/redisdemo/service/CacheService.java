package com.example.redisdemo.service;

import com.example.redisdemo.entity.User;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Spring Cache 抽象：@Cacheable / @CacheEvict。
 *
 * 【坑 7】@Cacheable 的方法如果同类内部自调用，缓存不生效（和 @Transactional 同理，AOP 代理问题）。
 * 【坑 8】缓存 key 默认用所有参数拼装；参数对象未重写 equals/hashCode 可能导致 key 不稳定。
 *   生产建议显式写 key = "#id" 这种 SpEL，稳定可读。
 * 【坑 9】缓存穿透：查不存在的数据会反复穿透到 DB。这里用 SimpleKey 缓存空值需谨慎，
 *   本工程 CacheConfig 选择 disableCachingNullValues，改由布隆过滤器/空值哨兵在业务层处理。
 */
@Service
public class CacheService {

    private final AtomicLong dbQueryCount = new AtomicLong(0);

    /** 模拟一个耗时的 DB 查询，用计数统计真实方法被调用了几次 */
    @Cacheable(value = "user", key = "#id", unless = "#result == null")
    public User getUserFromDb(Long id) {
        dbQueryCount.incrementAndGet();
        simulateSlowCall();
        return new User(id, "user-" + id, 20 + id.intValue() % 30);
    }

    /** 删除缓存：key 要和 @Cacheable 一致 */
    @CacheEvict(value = "user", key = "#id")
    public void evictUser(Long id) {
        // 删除后下次查询会重新走 DB
    }

    /** 清空 user 缓存所有条目 */
    @CacheEvict(value = "user", allEntries = true)
    public void clearAll() {
    }

    public long getDbQueryCount() {
        return dbQueryCount.get();
    }

    public void resetDbQueryCount() {
        dbQueryCount.set(0);
    }

    private void simulateSlowCall() {
        try {
            Thread.sleep(300);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
