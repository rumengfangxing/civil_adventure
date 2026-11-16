package civil_adventure.siege;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 敌对领地虚拟核心节点（Hostile Territory Node）。
 * 依附于宏观聚类（MacroCluster），负责跟踪：
 * - 核心质心 (Epicenter)
 * - 领地阶位 (Tier 1 ~ 3)
 * - 警戒张力值 (Alert Tension, 0.0 ~ 100.0%)
 * - 攻城反扑防抖锁死计时器 (Debounce Lockout)
 * - 节点级事件独立冷却表 (Event Cooldowns)
 */
public class HostileTerritoryNode {

    private int clusterId;
    private BlockPos epicenter;
    private byte factionIndex;
    private int tier = 1;
    private float threatScore = 0.0f;

    private float alertTension = 0.0f;
    private long lockoutUntilTick = 0L;
    private long lastDeductionTick = 0L;

    // 节点级事件独立冷却表，防止全局静态 Map 造成的跨领地/跨存档污染
    private final Map<ResourceLocation, Long> eventCooldowns = new ConcurrentHashMap<>();

    public HostileTerritoryNode(int clusterId, BlockPos epicenter, byte factionIndex, float initialScore) {
        this.clusterId = clusterId;
        this.epicenter = epicenter;
        this.factionIndex = factionIndex;
        this.threatScore = initialScore;
        recalculateTier();
    }

    public synchronized void updateClusterId(int newClusterId) {
        this.clusterId = newClusterId;
    }

    public synchronized void updateState(BlockPos newEpicenter, byte newFactionIdx, float newScore) {
        this.epicenter = newEpicenter;
        this.factionIndex = newFactionIdx;
        this.threatScore = newScore;
        recalculateTier();
    }

    private void recalculateTier() {
        if (threatScore < 500.0f) {
            this.tier = 1;
        } else if (threatScore < 2000.0f) {
            this.tier = 2;
        } else {
            this.tier = 3;
        }
    }

    /**
     * 当受到压制核心或破坏扣除威胁分时累积警戒张力值。
     * @param deductedScore 单次扣除的分值
     * @param currentTick 当前游戏 tick
     * @param multiplier 张力乘数（默认可传 2.0f）
     * @return 若张力达到 100% 且未处于冷却锁，返回 true 允许立即触发攻城反扑！
     */
    public synchronized boolean onScoreDeducted(float deductedScore, long currentTick, float multiplier) {
        this.lastDeductionTick = currentTick;
        if (isLockedOut(currentTick)) {
            return false; // 处于防抖锁死期，不触发连击灭顶
        }

        this.alertTension = Math.min(100.0f, this.alertTension + (deductedScore * multiplier));
        return this.alertTension >= 100.0f;
    }

    /**
     * 触发攻城后重置张力并进入防抖锁死期
     */
    public synchronized void triggerSiege(long currentTick, long lockoutDurationTicks) {
        this.alertTension = 0.0f;
        this.lockoutUntilTick = currentTick + lockoutDurationTicks;
    }

    public synchronized void setAlertTension(float tension) {
        this.alertTension = Math.max(0.0f, Math.min(100.0f, tension));
    }

    public synchronized void resetLockout() {
        this.lockoutUntilTick = 0L;
    }

    public synchronized void tickDecay(long currentTick) {
        if (this.alertTension > 0.0f && (currentTick - this.lastDeductionTick) > 200L) {
            this.alertTension = Math.max(0.0f, this.alertTension - 0.5f);
        }
    }

    public synchronized boolean isLockedOut(long currentTick) {
        return currentTick < lockoutUntilTick;
    }

    public synchronized long getRemainingLockoutTicks(long currentTick) {
        return Math.max(0L, lockoutUntilTick - currentTick);
    }

    public boolean isEventOnCooldown(ResourceLocation eventId, long currentTick) {
        Long cdEnd = eventCooldowns.get(eventId);
        if (cdEnd != null && cdEnd - currentTick > 720000L) { // 存档时间回跳防护
            eventCooldowns.remove(eventId);
            return false;
        }
        return cdEnd != null && currentTick < cdEnd;
    }

    public void setEventCooldown(ResourceLocation eventId, long cooldownEndTick) {
        eventCooldowns.put(eventId, cooldownEndTick);
    }

    // ── Getters ──
    public int getClusterId() { return clusterId; }
    public synchronized BlockPos getEpicenter() { return epicenter; }
    public synchronized byte getFactionIndex() { return factionIndex; }
    public synchronized int getTier() { return tier; }
    public synchronized float getThreatScore() { return threatScore; }
    public synchronized float getAlertTension() { return alertTension; }
    public synchronized long getLockoutUntilTick() { return lockoutUntilTick; }
    public synchronized long getLastDeductionTick() { return lastDeductionTick; }
}
