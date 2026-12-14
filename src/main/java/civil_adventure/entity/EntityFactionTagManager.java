package civil_adventure.entity;

import civil_adventure.CivilAdventureMod;
import civil_adventure.block.SuppressorRegistry;
import civil_adventure.cluster.MacroCluster;
import civil_adventure.data.AdventureEntityLoader;
import civil_adventure.data.EntityConfig;
import civil_adventure.faction.*;
import civil_adventure.faction.event.EntityFactionTagEvent;
import civil_adventure.siege.HostileTownRecord;
import civil_adventure.siege.HostileTownStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraftforge.common.MinecraftForge;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 双层增幅与生物【是 / 非】Tag 延时防抖租约管理器：
 * - 第一层（冒险区增幅）：派系通用 dominant_buffs + 按实体 ID / 实体标签 / 记分板 Tag 匹配的 entity_buff_rules，
 *   可同时施加属性、药水效果与临时记分板 Tag（离开领地后自动剥离）。
 * - 第二层（敌对城镇增幅）：查询钉在当前冒险区聚类上的所有同派系敌对城镇（派系校验不通过则不生效），
 *   多钉同时生效；同类属性/药水取最高值，不同方向/不同条目互补叠加；
 *   自动剔除被附近压制器（SuppressorRegistry）镇压的城镇增幅条目！
 */
public class EntityFactionTagManager {

    public static final int DEBOUNCE_GRACE_TICKS = 80;

    private static final class Lease {
        final LivingEntity entity;
        FactionDefinition faction;
        String attachedTag;
        boolean isWhitelisted;
        long lastActiveTick;
        int lastBuffSignature = 0;
        final Set<String> appliedAttrKeys = new HashSet<>();
        final Set<String> appliedGrantTags = new HashSet<>();

        Lease(LivingEntity entity, FactionDefinition faction, String tag, boolean isWhitelisted, long tick) {
            this.entity = entity;
            this.faction = faction;
            this.attachedTag = tag;
            this.isWhitelisted = isWhitelisted;
            this.lastActiveTick = tick;
        }

        void touch(long tick) {
            this.lastActiveTick = tick;
        }

        boolean isExpired(long currentTick) {
            return currentTick - lastActiveTick >= DEBOUNCE_GRACE_TICKS;
        }
    }

    private final Map<UUID, Lease> activeLeases = new ConcurrentHashMap<>();

    public void tick(ServerLevel level) {
        if (level.getGameTime() % 10 != 0) return;
        long currentTick = level.getGameTime();

        for (Entity entity : level.getAllEntities()) {
            if (!(entity instanceof LivingEntity living)) continue;
            if (!living.isAlive()) continue;

            BlockPos pos = living.blockPosition();
            var scoreSvc = CivilAdventureMod.getScoreService();
            MacroCluster cluster = scoreSvc != null ? scoreSvc.getClusterAt(level, pos) : null;

            if (cluster != null && cluster.hasDominance()) {
                FactionDefinition dominant = cluster.getDominantFaction();
                if (dominant != null) {
                    processEntityInDominantCluster(level, living, cluster, dominant, currentTick);
                    continue;
                }
            }

            if (!activeLeases.containsKey(living.getUUID()) && !living.getTags().isEmpty()) {
                scrubOrphanedFactionTags(living, null);
            }
        }

        cleanupExpiredLeases(level, currentTick);
    }

    public void reconcileOnLogin(LivingEntity entity, ServerLevel level) {
        if (entity == null || level == null) return;
        var scoreService = CivilAdventureMod.getScoreService();
        if (scoreService == null) {
            scrubOrphanedFactionTags(entity, null);
            return;
        }
        MacroCluster cluster = scoreService.getClusterAt(level, entity.blockPosition());
        if (cluster != null && cluster.hasDominance() && cluster.getDominantFaction() != null) {
            processEntityInDominantCluster(level, entity, cluster, cluster.getDominantFaction(), level.getGameTime());
        } else {
            activeLeases.remove(entity.getUUID());
            scrubOrphanedFactionTags(entity, null);
        }
    }

    private void scrubOrphanedFactionTags(LivingEntity entity, String keepTag) {
        Set<String> tags = entity.getTags();
        if (tags.isEmpty()) return;

        List<String> toRemove = null;
        for (FactionDefinition faction : FactionRegistry.getAllFactions()) {
            String isTag = faction.isTag();
            if (isTag != null && !isTag.isEmpty() && !isTag.equals(keepTag) && tags.contains(isTag)) {
                if (toRemove == null) toRemove = new ArrayList<>(2);
                toRemove.add(isTag);
            }
            String notTag = faction.notTag();
            if (notTag != null && !notTag.isEmpty() && !notTag.equals(keepTag) && tags.contains(notTag)) {
                if (toRemove == null) toRemove = new ArrayList<>(2);
                toRemove.add(notTag);
            }
            for (EntityBuffRule rule : faction.entityBuffRules()) {
                for (String gt : rule.grantTags()) {
                    if (gt != null && !gt.isEmpty() && !gt.equals(keepTag) && tags.contains(gt)) {
                        if (toRemove == null) toRemove = new ArrayList<>(2);
                        toRemove.add(gt);
                    }
                }
            }
            for (TownDirectionDef dir : faction.townDirections()) {
                for (TownBuffEntry buff : dir.buffs()) {
                    for (String gt : buff.grantTags()) {
                        if (gt != null && !gt.isEmpty() && !gt.equals(keepTag) && tags.contains(gt)) {
                            if (toRemove == null) toRemove = new ArrayList<>(2);
                            toRemove.add(gt);
                        }
                    }
                }
            }
        }

        if (toRemove != null) {
            for (String stale : toRemove) {
                entity.removeTag(stale);
            }
        }
    }

    private void processEntityInDominantCluster(ServerLevel level, LivingEntity entity,
                                                MacroCluster cluster, FactionDefinition dominant, long currentTick) {
        UUID uuid = entity.getUUID();
        boolean whitelisted = dominant.isWhitelistedEntity(entity);
        String targetTag = whitelisted ? dominant.isTag() : dominant.notTag();

        Lease lease = activeLeases.get(uuid);

        if (lease == null) {
            scrubOrphanedFactionTags(entity, targetTag);
            entity.addTag(targetTag);
            Lease newLease = new Lease(entity, dominant, targetTag, whitelisted, currentTick);
            refreshTwoLayerBuffs(level, entity, cluster, dominant, whitelisted, newLease, true);
            activeLeases.put(uuid, newLease);
            MinecraftForge.EVENT_BUS.post(new EntityFactionTagEvent.Attached(entity, dominant, List.of(targetTag)));
        } else {
            if (!lease.attachedTag.equals(targetTag)) {
                entity.removeTag(lease.attachedTag);
                removeAllAppliedBuffs(entity, lease);
                MinecraftForge.EVENT_BUS.post(new EntityFactionTagEvent.Removed(entity, lease.faction, List.of(lease.attachedTag)));

                scrubOrphanedFactionTags(entity, targetTag);
                entity.addTag(targetTag);
                lease.faction = dominant;
                lease.attachedTag = targetTag;
                lease.isWhitelisted = whitelisted;
                lease.lastBuffSignature = 0;

                refreshTwoLayerBuffs(level, entity, cluster, dominant, whitelisted, lease, true);
                MinecraftForge.EVENT_BUS.post(new EntityFactionTagEvent.Attached(entity, dominant, List.of(targetTag)));
            } else if (currentTick % 40 == 0) {
                // 每 2 秒重评一次双层增幅（感知压制器开启/切换镇压条目、城镇升级或锚点消失）
                refreshTwoLayerBuffs(level, entity, cluster, dominant, whitelisted, lease, false);
            }
            lease.touch(currentTick);
        }
    }

    private void cleanupExpiredLeases(ServerLevel level, long currentTick) {
        if (activeLeases.isEmpty()) return;

        Iterator<Map.Entry<UUID, Lease>> it = activeLeases.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Lease> entry = it.next();
            Lease lease = entry.getValue();
            if (lease.lastActiveTick == currentTick) continue;

            if (!lease.entity.isAlive() || lease.entity.isRemoved()) {
                lease.entity.removeTag(lease.attachedTag);
                removeAllAppliedBuffs(lease.entity, lease);
                it.remove();
                continue;
            }

            if (lease.entity.level() != level) {
                continue;
            }

            BlockPos pos = lease.entity.blockPosition();
            var scoreSvc = CivilAdventureMod.getScoreService();
            MacroCluster cluster = scoreSvc != null ? scoreSvc.getClusterAt(level, pos) : null;
            boolean stillInZone = cluster != null && cluster.hasDominance() &&
                    cluster.getDominantFaction() != null &&
                    cluster.getDominantFaction().id().equals(lease.faction.id());

            if (stillInZone) {
                lease.touch(currentTick);
                continue;
            }

            if (lease.isExpired(currentTick)) {
                lease.entity.removeTag(lease.attachedTag);
                removeAllAppliedBuffs(lease.entity, lease);
                it.remove();
                MinecraftForge.EVENT_BUS.post(new EntityFactionTagEvent.Removed(lease.entity, lease.faction, List.of(lease.attachedTag)));
            }
        }
    }

    // ===================================================================
    //  双层增幅计算引擎（第一层冒险区 + 第二层敌对城镇多钉叠加 + 压制器镇压剔除）
    // ===================================================================

    private void refreshTwoLayerBuffs(ServerLevel level, LivingEntity entity, MacroCluster cluster,
                                      FactionDefinition faction, boolean isWhitelisted, Lease lease, boolean forceApply) {
        // 合并容器：同类属性 (attrId|op) 取最大幅度，同类药水 (effId) 取最高等级
        Map<String, EntityConfig.AttrMod> mergedAttrs = new LinkedHashMap<>();
        Map<String, EntityConfig.EffectDef> mergedEffects = new LinkedHashMap<>();
        Set<String> mergedGrantTags = new LinkedHashSet<>();

        // ── 第一层：冒险区增幅（仅白名单生物吃派系通用增幅；精细规则按匹配条件生效） ──
        ResourceLocation entityKey = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        String entityId = entityKey != null ? entityKey.toString() : "";

        // 第一层通用增益：所有白名单生物始终享受派系基础属性/药水，再与精细规则叠加（同类取最高）
        if (isWhitelisted) {
            EntityConfig legacyCustom = AdventureEntityLoader.getConfig(entityId);
            List<EntityConfig.AttrMod> baseAttrs = (legacyCustom != null && !legacyCustom.attributes().isEmpty())
                    ? legacyCustom.attributes()
                    : faction.attributeModifiers();
            List<EntityConfig.EffectDef> baseEffects = (legacyCustom != null && !legacyCustom.effects().isEmpty())
                    ? legacyCustom.effects()
                    : faction.potionEffects();
            for (EntityConfig.AttrMod a : baseAttrs) mergeAttrHighest(mergedAttrs, a);
            for (EntityConfig.EffectDef e : baseEffects) mergeEffectHighest(mergedEffects, e);
        }

        for (EntityBuffRule rule : faction.entityBuffRules()) {
            if (rule.matches(entity)) {
                for (EntityConfig.AttrMod a : rule.attributes()) mergeAttrHighest(mergedAttrs, a);
                for (EntityConfig.EffectDef e : rule.effects()) mergeEffectHighest(mergedEffects, e);
                mergedGrantTags.addAll(rule.grantTags());
            }
        }

        // ── 第二层：钉在本冒险区聚类上的所有同派系敌对城镇（派系校验通过即多钉并存生效） ──
        List<HostileTownRecord> pinnedTowns = HostileTownStorage.get(level).getTownsInCluster(cluster, faction.id());
        if (!pinnedTowns.isEmpty()) {
            Set<String> jammedAtEntity = SuppressorRegistry.getJammedBuffIdsAt(level, entity.blockPosition());
            for (HostileTownRecord town : pinnedTowns) {
                TownDirectionDef dirDef = faction.getTownDirection(town.directionId());
                if (dirDef == null) continue;
                Set<String> jammedAtTown = SuppressorRegistry.getJammedBuffIdsAt(level, town.epicenter());

                for (TownBuffEntry buff : dirDef.getBuffsForTier(town.tier())) {
                    if (!buff.appliesTo(isWhitelisted)) continue;
                    // 若该增幅条目正被压制器镇压（覆盖实体或覆盖城镇点位），立即跳过切断！
                    if (jammedAtEntity.contains(buff.id()) || jammedAtTown.contains(buff.id())) {
                        continue;
                    }
                    for (EntityConfig.AttrMod a : buff.attributes()) mergeAttrHighest(mergedAttrs, a);
                    for (EntityConfig.EffectDef e : buff.effects()) mergeEffectHighest(mergedEffects, e);
                    mergedGrantTags.addAll(buff.grantTags());
                }
            }
        }

        int signature = computeBuffSignature(mergedAttrs, mergedGrantTags);
        if (forceApply || signature != lease.lastBuffSignature) {
            applyAttributesAndTags(entity, lease, mergedAttrs, mergedGrantTags);
            lease.lastBuffSignature = signature;
        }

        // 药水效果每次续期以维持不中断
        for (EntityConfig.EffectDef effDef : mergedEffects.values()) {
            try {
                MobEffect effect = BuiltInRegistries.MOB_EFFECT.get(new ResourceLocation(effDef.effectId()));
                if (effect == null) continue;
                entity.addEffect(new MobEffectInstance(effect, Math.max(80, effDef.duration()), effDef.amplifier(), false, false));
            } catch (Exception ignored) {}
        }
    }

    private static void mergeAttrHighest(Map<String, EntityConfig.AttrMod> map, EntityConfig.AttrMod candidate) {
        if (candidate == null || candidate.attributeId() == null) return;
        String key = candidate.attributeId() + "|" + candidate.operation().name();
        EntityConfig.AttrMod existing = map.get(key);
        if (existing == null || Math.abs(candidate.modifier()) > Math.abs(existing.modifier())) {
            map.put(key, candidate);
        }
    }

    private static void mergeEffectHighest(Map<String, EntityConfig.EffectDef> map, EntityConfig.EffectDef candidate) {
        if (candidate == null || candidate.effectId() == null) return;
        EntityConfig.EffectDef existing = map.get(candidate.effectId());
        if (existing == null || candidate.amplifier() > existing.amplifier()
                || (candidate.amplifier() == existing.amplifier() && candidate.duration() > existing.duration())) {
            map.put(candidate.effectId(), candidate);
        }
    }

    private static int computeBuffSignature(Map<String, EntityConfig.AttrMod> attrs, Set<String> grantTags) {
        int h = 1;
        for (Map.Entry<String, EntityConfig.AttrMod> e : attrs.entrySet()) {
            h = 31 * h + e.getKey().hashCode();
            h = 31 * h + Double.hashCode(e.getValue().modifier());
        }
        h = 31 * h + grantTags.hashCode();
        return h;
    }

    private void applyAttributesAndTags(LivingEntity entity, Lease lease,
                                        Map<String, EntityConfig.AttrMod> mergedAttrs, Set<String> mergedGrantTags) {
        String ns = "civil_adventure:buff:" + entity.getStringUUID();
        float prevMax = entity.getMaxHealth();
        float prevHealth = entity.getHealth();
        boolean wasFullHealth = prevHealth >= prevMax - 0.01f;

        // 1. 移除不再有效的旧属性修饰符
        for (String oldKey : List.copyOf(lease.appliedAttrKeys)) {
            if (!mergedAttrs.containsKey(oldKey)) {
                removeSingleAttr(entity, ns, oldKey);
                lease.appliedAttrKeys.remove(oldKey);
            }
        }

        // 2. 应用当前生效的属性修饰符
        for (Map.Entry<String, EntityConfig.AttrMod> e : mergedAttrs.entrySet()) {
            String key = e.getKey();
            EntityConfig.AttrMod attrDef = e.getValue();
            try {
                Attribute attribute = BuiltInRegistries.ATTRIBUTE.get(new ResourceLocation(attrDef.attributeId()));
                if (attribute == null) continue;
                AttributeInstance inst = entity.getAttribute(attribute);
                if (inst == null) continue;

                UUID modId = UUID.nameUUIDFromBytes((ns + ":" + key).getBytes());
                inst.removeModifier(modId);
                if (attrDef.modifier() != 0.0) {
                    inst.addTransientModifier(new AttributeModifier(
                            modId, "civil_adventure_two_layer_buff", attrDef.modifier(), attrDef.operation()));
                }
                lease.appliedAttrKeys.add(key);
            } catch (Exception ignored) {}
        }

        float newMax = entity.getMaxHealth();
        if (newMax > prevMax) {
            entity.setHealth(wasFullHealth ? newMax : Math.min(newMax, prevHealth * (newMax / prevMax)));
        } else if (entity.getHealth() > newMax) {
            entity.setHealth(newMax);
        }

        // 3. 同步临时记分板 grantTags
        for (String oldTag : List.copyOf(lease.appliedGrantTags)) {
            if (!mergedGrantTags.contains(oldTag)) {
                entity.removeTag(oldTag);
                lease.appliedGrantTags.remove(oldTag);
            }
        }
        for (String newTag : mergedGrantTags) {
            if (lease.appliedGrantTags.add(newTag)) {
                entity.addTag(newTag);
            }
        }
    }

    private void removeSingleAttr(LivingEntity entity, String ns, String key) {
        try {
            int sep = key.indexOf('|');
            String attrId = sep > 0 ? key.substring(0, sep) : key;
            Attribute attribute = BuiltInRegistries.ATTRIBUTE.get(new ResourceLocation(attrId));
            if (attribute == null) return;
            AttributeInstance inst = entity.getAttribute(attribute);
            if (inst == null) return;
            UUID modId = UUID.nameUUIDFromBytes((ns + ":" + key).getBytes());
            inst.removeModifier(modId);
        } catch (Exception ignored) {}
    }

    private void removeAllAppliedBuffs(LivingEntity entity, Lease lease) {
        String ns = "civil_adventure:buff:" + entity.getStringUUID();
        for (String key : lease.appliedAttrKeys) {
            removeSingleAttr(entity, ns, key);
        }
        lease.appliedAttrKeys.clear();

        for (String gt : lease.appliedGrantTags) {
            entity.removeTag(gt);
        }
        lease.appliedGrantTags.clear();

        if (entity.getHealth() > entity.getMaxHealth()) {
            entity.setHealth(entity.getMaxHealth());
        }
    }

    public Set<UUID> getBuffedEntityUUIDs() {
        Set<UUID> set = new HashSet<>();
        for (Map.Entry<UUID, Lease> e : activeLeases.entrySet()) {
            if (e.getValue().isWhitelisted) {
                set.add(e.getKey());
            }
        }
        return set;
    }

    public void onEntityRemoved(UUID uuid) {
        Lease removed = activeLeases.remove(uuid);
        if (removed != null && removed.entity.isAlive()) {
            removed.entity.removeTag(removed.attachedTag);
            removeAllAppliedBuffs(removed.entity, removed);
        }
    }

    public void clear() {
        for (Lease lease : activeLeases.values()) {
            if (lease.entity.isAlive()) {
                lease.entity.removeTag(lease.attachedTag);
                removeAllAppliedBuffs(lease.entity, lease);
            }
        }
        activeLeases.clear();
    }
}
