package civil_adventure.siege.event;

import civil_adventure.siege.HostileTownRecord;
import civil_adventure.siege.TownAnchor;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.eventbus.api.Event;

/**
 * 敌对城镇生命周期 Forge 事件集（供外部模组与 KubeJS 订阅定制通知或附加逻辑）。
 */
public abstract class HostileTownEvent extends Event {

    private final ServerLevel level;
    private final HostileTownRecord town;

    protected HostileTownEvent(ServerLevel level, HostileTownRecord town) {
        this.level = level;
        this.town = town;
    }

    public ServerLevel getLevel() { return level; }
    public HostileTownRecord getTown() { return town; }

    /**
     * 敌对城镇确立事件：外部可自定义弹窗标题、副标题、颜色、音效或静默该次弹窗。
     */
    public static class Established extends HostileTownEvent {
        private String notificationTitle;
        private String notificationSubtitle;
        private int notificationColorRgb;
        private String notificationSound;
        private boolean suppressNotification;

        public Established(ServerLevel level, HostileTownRecord town,
                           String title, String subtitle, int colorRgb, String sound) {
            super(level, town);
            this.notificationTitle = title;
            this.notificationSubtitle = subtitle;
            this.notificationColorRgb = colorRgb;
            this.notificationSound = sound;
            this.suppressNotification = false;
        }

        public String getNotificationTitle() { return notificationTitle; }
        public void setNotificationTitle(String title) { this.notificationTitle = title; }
        public String getNotificationSubtitle() { return notificationSubtitle; }
        public void setNotificationSubtitle(String subtitle) { this.notificationSubtitle = subtitle; }
        public int getNotificationColorRgb() { return notificationColorRgb; }
        public void setNotificationColorRgb(int colorRgb) { this.notificationColorRgb = colorRgb; }
        public String getNotificationSound() { return notificationSound; }
        public void setNotificationSound(String sound) { this.notificationSound = sound; }
        public boolean isNotificationSuppressed() { return suppressNotification; }
        public void setSuppressNotification(boolean suppress) { this.suppressNotification = suppress; }
    }

    /** 敌对城镇锚点归零或被攻克坍塌事件 */
    public static class Collapsed extends HostileTownEvent {
        public Collapsed(ServerLevel level, HostileTownRecord town) {
            super(level, town);
        }
    }

    /** 单个锚点被破坏事件 */
    public static class AnchorDestroyed extends HostileTownEvent {
        private final TownAnchor anchor;
        private final BlockPos pos;
        private final int remainingAnchors;

        public AnchorDestroyed(ServerLevel level, HostileTownRecord town, TownAnchor anchor, BlockPos pos, int remainingAnchors) {
            super(level, town);
            this.anchor = anchor;
            this.pos = pos;
            this.remainingAnchors = remainingAnchors;
        }

        public TownAnchor getAnchor() { return anchor; }
        public BlockPos getPos() { return pos; }
        public int getRemainingAnchors() { return remainingAnchors; }
    }

    /** 城镇分数与阶位变动事件 */
    public static class ScoreChanged extends HostileTownEvent {
        private final float oldScore;
        private final float newScore;
        private final int oldTier;
        private final int newTier;

        public ScoreChanged(ServerLevel level, HostileTownRecord town, float oldScore, float newScore, int oldTier, int newTier) {
            super(level, town);
            this.oldScore = oldScore;
            this.newScore = newScore;
            this.oldTier = oldTier;
            this.newTier = newTier;
        }

        public float getOldScore() { return oldScore; }
        public float getNewScore() { return newScore; }
        public int getOldTier() { return oldTier; }
        public int getNewTier() { return newTier; }
        public boolean isTierChanged() { return oldTier != newTier; }
    }
}
