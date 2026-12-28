package com.feijimiao.xianyuassistant.service.claude;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.feijimiao.xianyuassistant.service.SysSettingService;
import com.feijimiao.xianyuassistant.service.bo.SaveSettingReqBO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * 买家 CLI 绑定服务
 *
 * <p>替代原 PaymentValidator：web 版闲鱼不支持查询卖出的订单，改成后台手动绑定
 * （accountId, xyGoodsId, buyerUserId）三元组，命中后 Claude CLI 自动接待。</p>
 *
 * <p>V1 简化版：绑定数据存 sys_setting.buyer_cli_bindings JSON 字符串，
 * 通过 readWriteLock 保护内存缓存。后续可平滑迁移到独立表。</p>
 */
@Slf4j
@Service
public class BuyerCliBindingService {

    private static final String SETTING_KEY = "buyer_cli_bindings";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Autowired
    private SysSettingService sysSettingService;

    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
    private List<Binding> cache = new ArrayList<>();

    public static class Binding {
        public Long accountId;
        public String xyGoodsId;
        public String buyerUserId;
        public String buyerUserName;
        public Integer enabled;     // 1=启用, 0=禁用
        public String note;
    }

    /**
     * 判断该买家是否已被绑定 + 启用
     */
    public boolean isBound(Long accountId, String xyGoodsId, String buyerUserId) {
        // ensureLoaded() 必须在 readLock 外面调用：内部会获取 writeLock，
        // ReentrantReadWriteLock 不支持读锁→写锁升级，会死锁
        ensureLoaded();
        lock.readLock().lock();
        try {
            for (Binding b : cache) {
                if (b.accountId != null && b.accountId.equals(accountId)
                        && b.xyGoodsId != null && b.xyGoodsId.equals(xyGoodsId)
                        && b.buyerUserId != null && b.buyerUserId.equals(buyerUserId)
                        && b.enabled != null && b.enabled == 1) {
                    return true;
                }
            }
            return false;
        } finally {
            lock.readLock().unlock();
        }
    }

    public List<Binding> list(Long accountId, String xyGoodsId) {
        ensureLoaded();
        lock.readLock().lock();
        try {
            List<Binding> result = new ArrayList<>();
            for (Binding b : cache) {
                if (accountId != null && !accountId.equals(b.accountId)) continue;
                if (xyGoodsId != null && !xyGoodsId.isBlank() && !xyGoodsId.equals(b.xyGoodsId)) continue;
                result.add(b);
            }
            return result;
        } finally {
            lock.readLock().unlock();
        }
    }

    public Binding add(Long accountId, String xyGoodsId, String buyerUserId, String buyerUserName, String note) {
        Binding nb = new Binding();
        nb.accountId = accountId;
        nb.xyGoodsId = xyGoodsId;
        nb.buyerUserId = buyerUserId;
        nb.buyerUserName = buyerUserName;
        nb.note = note;
        nb.enabled = 1;
        ensureLoaded();
        lock.writeLock().lock();
        try {
            // 移除旧的同三元组
            cache.removeIf(b -> sameKey(b, nb));
            cache.add(nb);
            persist();
            return nb;
        } finally {
            lock.writeLock().unlock();
        }
    }

    public boolean toggle(Long accountId, String xyGoodsId, String buyerUserId, Integer enabled) {
        ensureLoaded();
        lock.writeLock().lock();
        try {
            boolean changed = false;
            for (Binding b : cache) {
                if (sameKey(b, newBinding(accountId, xyGoodsId, buyerUserId, null, null))) {
                    b.enabled = enabled;
                    changed = true;
                }
            }
            if (changed) persist();
            return changed;
        } finally {
            lock.writeLock().unlock();
        }
    }

    public boolean delete(Long accountId, String xyGoodsId, String buyerUserId) {
        ensureLoaded();
        lock.writeLock().lock();
        try {
            int before = cache.size();
            cache.removeIf(b -> sameKey(b, newBinding(accountId, xyGoodsId, buyerUserId, null, null)));
            boolean changed = cache.size() != before;
            if (changed) persist();
            return changed;
        } finally {
            lock.writeLock().unlock();
        }
    }

    public Optional<Binding> findOne(Long accountId, String xyGoodsId, String buyerUserId) {
        ensureLoaded();
        lock.readLock().lock();
        try {
            for (Binding b : cache) {
                if (sameKey(b, newBinding(accountId, xyGoodsId, buyerUserId, null, null))) return Optional.of(b);
            }
            return Optional.empty();
        } finally {
            lock.readLock().unlock();
        }
    }

    private void ensureLoaded() {
        if (!cache.isEmpty()) return;
        // 双检：写锁下重新加载
        lock.writeLock().lock();
        try {
            if (!cache.isEmpty()) return;
            String json = sysSettingService.getSettingValue(SETTING_KEY);
            if (json == null || json.isBlank()) {
                cache = new ArrayList<>();
                return;
            }
            try {
                cache = MAPPER.readValue(json, new TypeReference<List<Binding>>() {});
                if (cache == null) cache = new ArrayList<>();
                log.info("[BuyerCliBinding] 加载绑定: 共 {} 条", cache.size());
            } catch (Exception e) {
                log.warn("[BuyerCliBinding] 解析绑定 JSON 失败，重置为空: {}", e.getMessage());
                cache = new ArrayList<>();
            }
        } finally {
            lock.writeLock().unlock();
        }
    }

    private void persist() {
        try {
            String json = MAPPER.writeValueAsString(cache);
            SaveSettingReqBO reqBO = new SaveSettingReqBO();
            reqBO.setSettingKey(SETTING_KEY);
            reqBO.setSettingValue(json);
            reqBO.setSettingDesc("买家 CLI 绑定（JSON 数组，每个对象含 accountId/xyGoodsId/buyerUserId/enabled 等）");
            sysSettingService.saveSetting(reqBO);
        } catch (Exception e) {
            log.error("[BuyerCliBinding] 持久化失败", e);
        }
    }

    private static boolean sameKey(Binding a, Binding b) {
        return a != null && b != null
                && a.accountId != null && a.accountId.equals(b.accountId)
                && a.xyGoodsId != null && a.xyGoodsId.equals(b.xyGoodsId)
                && a.buyerUserId != null && a.buyerUserId.equals(b.buyerUserId);
    }

    private static Binding newBinding(Long accountId, String xyGoodsId, String buyerUserId,
                                      String buyerUserName, String note) {
        Binding b = new Binding();
        b.accountId = accountId;
        b.xyGoodsId = xyGoodsId;
        b.buyerUserId = buyerUserId;
        b.buyerUserName = buyerUserName;
        b.note = note;
        return b;
    }
}
