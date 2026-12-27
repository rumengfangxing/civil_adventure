package civil_adventure.compat;

import civil_adventure.CivilAdventureMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraftforge.fml.ModList;

import javax.annotation.Nullable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Locale;

/**
 * Soft-dependency reflection bridge for CityWorld (1.20.1).
 * Never references CityWorld classes at compile time so civil_adventure
 * loads cleanly when CityWorld is absent.
 */
public final class CityWorldCompat {

    public static final String CITYWORLD_MOD_ID = "cityworld";

    public static final ResourceLocation VIRTUAL_DEAD_CITY = new ResourceLocation(CITYWORLD_MOD_ID, "dead_city_district");
    public static final ResourceLocation VIRTUAL_DEAD_INDUSTRIAL = new ResourceLocation(CITYWORLD_MOD_ID, "dead_city_industrial");
    public static final ResourceLocation VIRTUAL_DEAD_BUNKER = new ResourceLocation(CITYWORLD_MOD_ID, "dead_city_bunker");
    public static final ResourceLocation VIRTUAL_NETHER_RUIN = new ResourceLocation(CITYWORLD_MOD_ID, "nether_ruin_district");
    public static final ResourceLocation VIRTUAL_LIVING_CITY = new ResourceLocation(CITYWORLD_MOD_ID, "living_city_district");

    public record ChunkLotSample(
            boolean planned,
            boolean built,
            @Nullable ResourceLocation virtualStructureId,
            boolean centerCandidate,
            int streetLevel
    ) {
        public static final ChunkLotSample PENDING = new ChunkLotSample(false, false, null, false, 64);
        public static final ChunkLotSample EMPTY = new ChunkLotSample(true, false, null, false, 64);
    }

    private static volatile boolean reflectionInitAttempted = false;
    private static volatile boolean reflectionAvailable = false;

    private static Class<?> chunkGeneratorClass;
    private static Method getContextMethod;
    private static Method effectiveSettingsEntryMethod;

    private static Field worldStyleField;
    private static Field worldEnvironmentField;
    private static Field streetLevelField;
    private static Method isApocalypseStyleMethod;
    private static Method isApocalypseAtMethod;
    private static Method kindAtMethod;
    private static Method enterZoneMethod;
    private static Method exitZoneMethod;
    private static Method peekPlatMapMethod;
    private static Method planPlatMapAsyncMethod;

    private static Field platMapContextField;
    private static Method getMapLotMethod;
    private static Method getSchematicFamilyMethod;
    private static Field lotStyleField;

    private CityWorldCompat() {}

    public static boolean isLoaded() {
        return ModList.get().isLoaded(CITYWORLD_MOD_ID);
    }

    private static boolean ensureReflection() {
        if (!isLoaded()) {
            return false;
        }
        if (reflectionInitAttempted) {
            return reflectionAvailable;
        }
        synchronized (CityWorldCompat.class) {
            if (reflectionInitAttempted) {
                return reflectionAvailable;
            }
            reflectionInitAttempted = true;
            try {
                chunkGeneratorClass = Class.forName("me.daddychurchill.CityWorld.worldgen.CityWorldChunkGenerator");
                getContextMethod = chunkGeneratorClass.getMethod("getContext", LevelHeightAccessor.class);
                effectiveSettingsEntryMethod = chunkGeneratorClass.getMethod("effectiveSettingsEntry");

                Class<?> genClass = Class.forName("me.daddychurchill.CityWorld.CityWorldGenerator");
                worldStyleField = genClass.getField("worldStyle");
                worldEnvironmentField = genClass.getField("worldEnvironment");
                streetLevelField = genClass.getField("streetLevel");
                isApocalypseStyleMethod = genClass.getMethod("isApocalypseStyle");
                try {
                    isApocalypseAtMethod = genClass.getMethod("isApocalypseAt", int.class, int.class);
                } catch (Throwable ignored) {
                    isApocalypseAtMethod = null;
                }
                try {
                    kindAtMethod = genClass.getMethod("kindAt", int.class, int.class);
                    Class<?> dealtClass = kindAtMethod.getReturnType();
                    enterZoneMethod = genClass.getMethod("enterZone", dealtClass);
                    exitZoneMethod = genClass.getMethod("exitZone", dealtClass);
                } catch (Throwable ignored) {
                    kindAtMethod = null;
                    enterZoneMethod = null;
                    exitZoneMethod = null;
                }
                peekPlatMapMethod = genClass.getMethod("peekPlatMap", int.class, int.class);
                planPlatMapAsyncMethod = genClass.getMethod("planPlatMapAsync", int.class, int.class);

                Class<?> platMapClass = Class.forName("me.daddychurchill.CityWorld.Support.PlatMap");
                platMapContextField = platMapClass.getField("context");
                getMapLotMethod = platMapClass.getMethod("getMapLot", int.class, int.class);
                getSchematicFamilyMethod = platMapContextField.getType().getMethod("getSchematicFamily");

                Class<?> platLotClass = Class.forName("me.daddychurchill.CityWorld.Plats.PlatLot");
                lotStyleField = platLotClass.getField("style");

                reflectionAvailable = true;
            } catch (Throwable t) {
                CivilAdventureMod.LOGGER.warn("[civil_adventure] CityWorld detected but reflection init failed; CityWorld probe disabled: {}", t.toString());
                reflectionAvailable = false;
            }
            return reflectionAvailable;
        }
    }

    public static boolean isCityWorldLevel(@Nullable ServerLevel level) {
        if (level == null || !ensureReflection()) {
            return false;
        }
        ChunkGenerator gen = level.getChunkSource().getGenerator();
        return chunkGeneratorClass.isInstance(gen);
    }

    public static String getEffectiveSettingsEntry(ServerLevel level) {
        if (!isCityWorldLevel(level)) {
            return "";
        }
        try {
            Object res = effectiveSettingsEntryMethod.invoke(level.getChunkSource().getGenerator());
            return res != null ? res.toString() : "";
        } catch (Throwable t) {
            return "";
        }
    }

    /**
     * Non-blocking probe for a single chunk.
     * Uses peekPlatMap first; if cold, schedules planPlatMapAsync on CityWorld's Planners.POOL
     * and returns ChunkLotSample.PENDING without blocking Worker-Main or the server thread.
     */
    @Nullable
    public static ChunkLotSample probeChunkNonBlocking(ServerLevel level, int cx, int cz) {
        if (!isCityWorldLevel(level)) {
            return null;
        }
        try {
            ChunkGenerator gen = level.getChunkSource().getGenerator();
            Object cwGen = getContextMethod.invoke(gen, level);
            if (cwGen == null) {
                return ChunkLotSample.EMPTY;
            }

            Object platMap = peekPlatMapMethod.invoke(cwGen, cx, cz);
            if (platMap == null) {
                planPlatMapAsyncMethod.invoke(cwGen, cx, cz);
                return ChunkLotSample.PENDING;
            }

            Object lot = getMapLotMethod.invoke(platMap, cx, cz);
            if (lot == null) {
                return ChunkLotSample.EMPTY;
            }

            Object styleObj = lotStyleField.get(lot);
            String lotStyle = styleObj != null ? ((Enum<?>) styleObj).name() : "";
            String lotClass = lot.getClass().getSimpleName();
            String lotClassLower = lotClass.toLowerCase(Locale.ROOT);

            boolean isPlaza = lotClassLower.contains("plaza");
            if ("NATURE".equals(lotStyle) && !isPlaza) {
                return ChunkLotSample.EMPTY;
            }

            boolean isBuiltStyle = isPlaza
                    || "STRUCTURE".equals(lotStyle)
                    || "ROAD".equals(lotStyle)
                    || "ROUNDABOUT".equals(lotStyle);
            if (!isBuiltStyle) {
                return ChunkLotSample.EMPTY;
            }

            Object dataContext = platMapContextField.get(platMap);
            String contextFamily = "";
            if (dataContext != null) {
                Object famObj = getSchematicFamilyMethod.invoke(dataContext);
                if (famObj instanceof Enum<?> famEnum) {
                    contextFamily = famEnum.name();
                }
            }

            Object envObj = worldEnvironmentField.get(cwGen);
            String worldEnv = envObj instanceof Enum<?> envEnum ? envEnum.name() : "";

            Object wsObj = worldStyleField.get(cwGen);
            String worldStyle = wsObj instanceof Enum<?> wsEnum ? wsEnum.name() : "";

            boolean isApocalypse = resolveIsApocalypseAt(cwGen, cx, cz);
            int streetLevel = streetLevelField.getInt(cwGen);

            ResourceLocation virtualId = classifyLot(worldEnv, worldStyle, isApocalypse, lotStyle, lotClassLower, contextFamily, isPlaza);
            if (virtualId == null) {
                return ChunkLotSample.EMPTY;
            }

            boolean centerCandidate = isPlaza
                    || lotClassLower.contains("roundaboutcenter")
                    || lotClassLower.contains("governmentbuilding")
                    || lotClassLower.contains("governmentmonument")
                    || "HIGHRISE".equals(contextFamily);

            return new ChunkLotSample(true, true, virtualId, centerCandidate, streetLevel);
        } catch (Throwable t) {
            return ChunkLotSample.EMPTY;
        }
    }

    /**
     * CityWorld 8.0.0 混合分区 (Zones) 兼容：
     * 优先使用无线程状态副作用的 isApocalypseAt(cx, cz)；若不存在则回退到 enterZone(kindAt(cx, cz)) / exitZone；
     * CityWorld 7.x 无分区 API 时平稳回退到全局 isApocalypseStyle()。
     */
    private static boolean resolveIsApocalypseAt(Object cwGen, int cx, int cz) throws Throwable {
        if (isApocalypseAtMethod != null) {
            return Boolean.TRUE.equals(isApocalypseAtMethod.invoke(cwGen, cx, cz));
        }
        if (kindAtMethod != null && enterZoneMethod != null && exitZoneMethod != null) {
            Object dealt = kindAtMethod.invoke(cwGen, cx, cz);
            Object prev = enterZoneMethod.invoke(null, dealt);
            try {
                return Boolean.TRUE.equals(isApocalypseStyleMethod.invoke(cwGen));
            } finally {
                exitZoneMethod.invoke(null, prev);
            }
        }
        return Boolean.TRUE.equals(isApocalypseStyleMethod.invoke(cwGen));
    }

    @Nullable
    private static ResourceLocation classifyLot(
            String worldEnv,
            String worldStyle,
            boolean isApocalypse,
            String lotStyle,
            String lotClassLower,
            String contextFamily,
            boolean isPlaza
    ) {
        if ("NETHER".equals(worldEnv)) {
            return VIRTUAL_NETHER_RUIN;
        }

        if (!isApocalypse && !"DESTROYED".equals(worldStyle)) {
            if (!isPlaza && ("FARM".equals(contextFamily)
                    || "OUTLAND".equals(contextFamily)
                    || "NATURE".equals(contextFamily)
                    || "ASTRAL".equals(contextFamily))) {
                return null;
            }
            return VIRTUAL_LIVING_CITY;
        }

        if ("NORMAL".equals(worldEnv)) {
            if (lotClassLower.contains("bunker") || lotClassLower.contains("vault")) {
                return VIRTUAL_DEAD_BUNKER;
            }
            if (lotClassLower.contains("industrial")
                    || lotClassLower.contains("factory")
                    || lotClassLower.contains("mine")
                    || lotClassLower.contains("gravelworks")
                    || lotClassLower.contains("storage")
                    || lotClassLower.contains("warehouse")
                    || lotClassLower.contains("silo")
                    || lotClassLower.contains("gasometer")
                    || lotClassLower.contains("oilplatform")
                    || lotClassLower.contains("woodworks")
                    || ("STRUCTURE".equals(lotStyle) && "INDUSTRIAL".equals(contextFamily))) {
                return VIRTUAL_DEAD_INDUSTRIAL;
            }
            return VIRTUAL_DEAD_CITY;
        }

        return null;
    }
}
