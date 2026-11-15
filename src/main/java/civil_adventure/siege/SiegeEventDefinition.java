package civil_adventure.siege;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * 攻城事件定义：解析自数据包 data/<ns>/adventure_siege_events/*.json
 */
public class SiegeEventDefinition {

    private final ResourceLocation id;
    private final ResourceLocation factionId;
    private final List<JsonObject> triggers = new ArrayList<>();
    private final List<JsonObject> conditions = new ArrayList<>();
    private final List<JsonObject> probes = new ArrayList<>();
    private final List<JsonObject> actions = new ArrayList<>();

    public SiegeEventDefinition(ResourceLocation id, JsonObject root) {
        this.id = id;
        this.factionId = root.has("faction") ? new ResourceLocation(root.get("faction").getAsString()) : null;

        parseList(root, "triggers", triggers);
        parseList(root, "conditions", conditions);
        parseList(root, "probes", probes);
        parseList(root, "actions", actions);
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
    public ResourceLocation getFactionId() { return factionId; }
    public List<JsonObject> getTriggers() { return triggers; }
    public List<JsonObject> getConditions() { return conditions; }
    public List<JsonObject> getProbes() { return probes; }
    public List<JsonObject> getActions() { return actions; }
}
