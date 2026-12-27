package civil_adventure.siege;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 攻城与敌对城镇事件定义：解析自数据包 data/<ns>/adventure_siege_events/*.json
 */
public class SiegeEventDefinition {

    private final ResourceLocation id;
    private final JsonObject root;
    private final ResourceLocation factionId;
    private final Set<ResourceLocation> dimensions = new HashSet<>();
    private final Set<ResourceLocation> excludedDimensions = new HashSet<>();
    private final List<JsonObject> triggers = new ArrayList<>();
    private final List<JsonObject> conditions = new ArrayList<>();
    private final List<JsonObject> probes = new ArrayList<>();
    private final List<JsonObject> actions = new ArrayList<>();

    public SiegeEventDefinition(ResourceLocation id, JsonObject root) {
        this.id = id;
        this.root = root != null ? root : new JsonObject();
        this.factionId = this.root.has("faction") ? new ResourceLocation(this.root.get("faction").getAsString()) : null;

        parseDimensionSet(this.root, "dimensions", dimensions);
        parseDimensionSet(this.root, "excluded_dimensions", excludedDimensions);
        parseList(this.root, "triggers", triggers);
        parseList(this.root, "conditions", conditions);
        parseList(this.root, "probes", probes);
        parseList(this.root, "actions", actions);
    }

    private void parseDimensionSet(JsonObject root, String key, Set<ResourceLocation> target) {
        if (root.has(key) && root.get(key).isJsonArray()) {
            JsonArray arr = root.getAsJsonArray(key);
            for (JsonElement el : arr) {
                if (el.isJsonPrimitive() && el.getAsJsonPrimitive().isString()) {
                    ResourceLocation rl = ResourceLocation.tryParse(el.getAsString().trim());
                    if (rl != null) {
                        target.add(rl);
                    }
                }
            }
        }
    }

    private void parseList(JsonObject root, String key, List<JsonObject> target) {
        if (root.has(key) && root.get(key).isJsonArray()) {
            JsonArray arr = root.getAsJsonArray(key);
            for (JsonElement el : arr) {
                if (el.isJsonObject()) {
                    target.add(el.getAsJsonObject());
                }
            }
        }
    }

    public ResourceLocation getId() { return id; }
    public JsonObject getRoot() { return root; }
    public ResourceLocation getFactionId() { return factionId; }
    public List<JsonObject> getTriggers() { return triggers; }
    public List<JsonObject> getConditions() { return conditions; }
    public List<JsonObject> getProbes() { return probes; }
    public List<JsonObject> getActions() { return actions; }
    public Set<ResourceLocation> getDimensions() { return Collections.unmodifiableSet(dimensions); }
    public Set<ResourceLocation> getExcludedDimensions() { return Collections.unmodifiableSet(excludedDimensions); }

    public boolean matchesDimension(ResourceLocation dim) {
        if (dim == null) return true;
        if (!excludedDimensions.isEmpty() && excludedDimensions.contains(dim)) {
            return false;
        }
        if (!dimensions.isEmpty() && !dimensions.contains(dim)) {
            return false;
        }
        return true;
    }
}
