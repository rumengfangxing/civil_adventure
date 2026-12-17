package civil_adventure.client;

import civil_adventure.CivilAdventureMod;
import civil_adventure.client.gui.WorldTerminalScreen;
import civil_adventure.network.WorldTerminalActionPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;

import javax.annotation.Nullable;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.List;
import java.util.UUID;

/**
 * 客户端世界终端战术大地图会话状态管理器：
 * - 右键世界终端时激活，通过反射直接打开 Xaero 世界地图（GuiMap）；未安装 Xaero 时自动降级回 WorldTerminalScreen；
 * - 平常按 M 打开的普通 Xaero 地图不激活此会话，保持零侵入；
 * - 维护侧边栏、筛选开关、标点放置模式、选中标注与镜头平滑定位目标。
 */
public final class WorldTerminalSession {

    public static final int TAB_TOWNS = 0;
    public static final int TAB_PINS = 1;
    public static final int TAB_SUPPRESSORS = 2;

    private static final int SCOUTED_UPLOAD_BATCH = 1024;

    private static volatile boolean active = false;
    private static volatile boolean preserveNextClose = false;
    private static ResourceLocation dimension = null;
    private static BlockPos terminalPos = BlockPos.ZERO;

    private static boolean drawerOpen = true;
    private static int drawerTab = TAB_TOWNS;
    private static int drawerScroll = 0;

    private static boolean showPins = true;
    private static boolean showSuppressors = true;
    private static boolean pinPlacementMode = false;
    private static String factionFilter = ""; // "" 表示全部派系

    @Nullable
    private static UUID selectedPinId = null;

    // 镜头平滑定位目标（由 GuiMapMixin.renderPreDropdown 消费）
    private static boolean hasCameraTarget = false;
    private static double targetCameraX = 0.0;
    private static double targetCameraZ = 0.0;

    // 最近一帧的 Xaero 视口坐标变换参数（供鼠标点击与屏幕/世界坐标互转）
    private static double lastCameraX = 0.0;
    private static double lastCameraZ = 0.0;
    private static double lastEffectiveScale = 1.0;
    private static int lastScreenWidth = 1;
    private static int lastScreenHeight = 1;

    private WorldTerminalSession() {}

    public static boolean isActive() { return active; }
    public static ResourceLocation getDimension() { return dimension; }
    public static BlockPos getTerminalPos() { return terminalPos; }

    public static boolean isDrawerOpen() { return drawerOpen; }
    public static void toggleDrawer() { drawerOpen = !drawerOpen; }
    public static int getDrawerTab() { return drawerTab; }
    public static void setDrawerTab(int tab) { drawerTab = tab; drawerScroll = 0; }
    public static int getDrawerScroll() { return drawerScroll; }
    public static void setDrawerScroll(int scroll) { drawerScroll = Math.max(0, scroll); }

    public static boolean isShowPins() { return showPins; }
    public static void toggleShowPins() { showPins = !showPins; if (!showPins) selectedPinId = null; }
    public static boolean isShowSuppressors() { return showSuppressors; }
    public static void toggleShowSuppressors() { showSuppressors = !showSuppressors; }

    public static boolean isPinPlacementMode() { return pinPlacementMode; }
    public static void setPinPlacementMode(boolean v) { pinPlacementMode = v; if (v) selectedPinId = null; }
    public static void togglePinPlacementMode() { setPinPlacementMode(!pinPlacementMode); }

    public static String getFactionFilter() { return factionFilter; }
    public static void setFactionFilter(String f) { factionFilter = f != null ? f : ""; }

    @Nullable
    public static UUID getSelectedPinId() { return selectedPinId; }
    public static void setSelectedPinId(@Nullable UUID id) { selectedPinId = id; if (id != null) pinPlacementMode = false; }

    public static void requestCameraFocus(double worldX, double worldZ) {
        targetCameraX = worldX;
        targetCameraZ = worldZ;
        hasCameraTarget = true;
    }

    public static boolean hasCameraTarget() { return hasCameraTarget; }
    public static double getTargetCameraX() { return targetCameraX; }
    public static double getTargetCameraZ() { return targetCameraZ; }
    public static void clearCameraTarget() { hasCameraTarget = false; }

    public static void updateViewport(double camX, double camZ, double effectiveScale, int width, int height) {
        lastCameraX = camX;
        lastCameraZ = camZ;
        lastEffectiveScale = effectiveScale > 0.0 ? effectiveScale : 1.0;
        lastScreenWidth = Math.max(1, width);
        lastScreenHeight = Math.max(1, height);
    }

    public static double screenToWorldX(double mouseX) {
        return (mouseX - lastScreenWidth / 2.0) / lastEffectiveScale + lastCameraX;
    }

    public static double screenToWorldZ(double mouseY) {
        return (mouseY - lastScreenHeight / 2.0) / lastEffectiveScale + lastCameraZ;
    }

    public static double worldToScreenX(double worldX) {
        return (worldX - lastCameraX) * lastEffectiveScale + lastScreenWidth / 2.0;
    }

    public static double worldToScreenZ(double worldZ) {
        return (worldZ - lastCameraZ) * lastEffectiveScale + lastScreenHeight / 2.0;
    }

    public static boolean isXaeroGuiMap(@Nullable Screen screen) {
        return screen != null && "xaero.map.gui.GuiMap".equals(screen.getClass().getName());
    }

    public static void setPreserveNextClose(boolean preserve) {
        preserveNextClose = preserve;
    }

    public static void onGuiMapClosed() {
        if (preserveNextClose) {
            preserveNextClose = false;
            return;
        }
        closeSession();
    }

    public static void closeSession() {
        active = false;
        preserveNextClose = false;
        pinPlacementMode = false;
        selectedPinId = null;
        hasCameraTarget = false;
    }

    /**
     * 打开世界终端：优先反射拉起 Xaero 世界地图进入战术终端模式，未安装 Xaero 时回退至 WorldTerminalScreen。
     */
    public static void openTerminalMap(ResourceLocation dim, BlockPos pos) {
        Minecraft mc = Minecraft.getInstance();
        dimension = dim;
        terminalPos = pos != null ? pos.immutable() : BlockPos.ZERO;
        selectedPinId = null;
        pinPlacementMode = false;
        hasCameraTarget = false;
        preserveNextClose = false;

        Screen xaeroMap = tryCreateXaeroGuiMap(mc);
        if (xaeroMap != null) {
            active = true;
            mc.setScreen(xaeroMap);
        } else {
            active = false;
            mc.setScreen(new WorldTerminalScreen(dim, terminalPos));
        }
    }

    @Nullable
    private static Screen tryCreateXaeroGuiMap(Minecraft mc) {
        try {
            Class<?> sessionCls = Class.forName("xaero.map.WorldMapSession");
            Method getCurrent = sessionCls.getMethod("getCurrentSession");
            Object session = getCurrent.invoke(null);
            if (session == null) return null;

            Method getProcessor = sessionCls.getMethod("getMapProcessor");
            Object mapProcessor = getProcessor.invoke(session);
            if (mapProcessor == null) return null;

            Class<?> procCls = Class.forName("xaero.map.MapProcessor");
            Class<?> guiMapCls = Class.forName("xaero.map.gui.GuiMap");
            Constructor<?> ctor = guiMapCls.getConstructor(Screen.class, Screen.class, procCls, Entity.class);
            Entity cam = mc.getCameraEntity() != null ? mc.getCameraEntity() : mc.player;
            Object gui = ctor.newInstance(null, null, mapProcessor, cam);
            return (gui instanceof Screen s) ? s : null;
        } catch (Throwable t) {
            CivilAdventureMod.LOGGER.debug("[civil_adventure] Xaero GuiMap 不可用，降级回内置终端界面: {}", t.toString());
            return null;
        }
    }

    // ==================== C2S 网络指令快捷发送 ====================

    public static void sendScoutedUpload() {
        if (dimension == null) return;
        long rev = ClientClusterCache.getTerminalRevision(dimension);
        List<Long> keys = ClientClusterCache.exportScoutedChunkKeys(dimension);
        if (keys.isEmpty()) {
            CivilAdventureMod.CHANNEL.sendToServer(
                    WorldTerminalActionPayload.uploadScouted(terminalPos, rev, List.of())
            );
            return;
        }
        for (int i = 0; i < keys.size(); i += SCOUTED_UPLOAD_BATCH) {
            int end = Math.min(keys.size(), i + SCOUTED_UPLOAD_BATCH);
            CivilAdventureMod.CHANNEL.sendToServer(
                    WorldTerminalActionPayload.uploadScouted(terminalPos, rev, List.copyOf(keys.subList(i, end)))
            );
        }
    }

    public static void sendPull() {
        if (dimension == null) return;
        long rev = ClientClusterCache.getTerminalRevision(dimension);
        CivilAdventureMod.CHANNEL.sendToServer(WorldTerminalActionPayload.pull(terminalPos, rev));
    }

    public static void sendAddOrEditPin(@Nullable UUID editId, int x, int y, int z, String iconId, String text) {
        if (dimension == null) return;
        long rev = ClientClusterCache.getTerminalRevision(dimension);
        CivilAdventureMod.CHANNEL.sendToServer(
                WorldTerminalActionPayload.addOrEditPin(terminalPos, rev, editId, x, y, z, iconId, text)
        );
    }

    public static void sendDeletePin(UUID pinId) {
        if (dimension == null || pinId == null) return;
        long rev = ClientClusterCache.getTerminalRevision(dimension);
        CivilAdventureMod.CHANNEL.sendToServer(WorldTerminalActionPayload.deletePin(terminalPos, rev, pinId));
        if (pinId.equals(selectedPinId)) selectedPinId = null;
    }

    public static void sendToggleReaction(UUID pinId, String iconId) {
        if (dimension == null || pinId == null) return;
        long rev = ClientClusterCache.getTerminalRevision(dimension);
        CivilAdventureMod.CHANNEL.sendToServer(WorldTerminalActionPayload.toggleReaction(terminalPos, rev, pinId, iconId));
    }

    public static void sendDismissStaleTown(UUID townId) {
        if (dimension == null || townId == null) return;
        long rev = ClientClusterCache.getTerminalRevision(dimension);
        CivilAdventureMod.CHANNEL.sendToServer(WorldTerminalActionPayload.dismissStaleTown(terminalPos, rev, townId));
    }
}
