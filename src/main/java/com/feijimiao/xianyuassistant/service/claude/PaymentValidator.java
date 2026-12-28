package com.feijimiao.xianyuassistant.service.claude;

import com.feijimiao.xianyuassistant.mapper.XianyuGoodsOrderMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 支付校验器
 * 校验买家是否对该商品存在已付款订单（state != -1）。
 * 带 60 秒内存缓存，避免对同一买家/商品重复查询。
 */
@Slf4j
@Component
public class PaymentValidator {

    private static final Duration CACHE_TTL = Duration.ofSeconds(60);

    @Autowired
    private XianyuGoodsOrderMapper goodsOrderMapper;

    /** key = accountId:xyGoodsId:buyerUserId，value = (hasPaid, cachedAt) */
    private final ConcurrentHashMap<String, CacheEntry> cache = new ConcurrentHashMap<>();

    /**
     * 判断该买家是否对该商品存在已付款订单
     */
    public boolean hasPaidOrder(Long accountId, String xyGoodsId, String buyerUserId) {
        if (accountId == null || xyGoodsId == null || xyGoodsId.isBlank() || buyerUserId == null || buyerUserId.isBlank()) {
            return false;
        }
        String key = accountId + ":" + xyGoodsId + ":" + buyerUserId;
        CacheEntry cached = cache.get(key);
        Instant now = Instant.now();
        if (cached != null && Duration.between(cached.cachedAt, now).compareTo(CACHE_TTL) < 0) {
            return cached.hasPaid;
        }
        boolean hasPaid;
        try {
            int count = goodsOrderMapper.countPaidOrderForBuyer(accountId, xyGoodsId, buyerUserId);
            hasPaid = count > 0;
        } catch (Exception e) {
            log.error("[PaymentValidator] 查询订单失败: accountId={}, xyGoodsId={}, buyerUserId={}",
                    accountId, xyGoodsId, buyerUserId, e);
            hasPaid = false;
        }
        cache.put(key, new CacheEntry(hasPaid, now));
        return hasPaid;
    }

    /** 清空缓存（订单状态变更时调用） */
    public void invalidateAll() {
        cache.clear();
    }

    private static final class CacheEntry {
        final boolean hasPaid;
        final Instant cachedAt;
        CacheEntry(boolean hasPaid, Instant cachedAt) {
            this.hasPaid = hasPaid;
            this.cachedAt = cachedAt;
        }
    }
}