package civil_adventure.siege;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * 攻城与敌对城镇事件定义：解析自数据包 data/<ns>/adventure_siege_events/*.json
 */
public class SiegeEventDefinition {

    private final ResourceLocation id;
    private final JsonObject root;
    private final ResourceLocation factionId;
    private final List<JsonObject> triggers = new ArrayList<>();
    private final List<JsonObject> conditions = new ArrayList<>();
    private final List<JsonObject> probes = new ArrayList<>();
    private final List<JsonObject> actions = new ArrayList<>();

    public SiegeEventDefinition(ResourceLocation id, JsonObject root) {
        this.id = id;
        this.root = root != null ? root : new JsonObject();
        this.factionId = this.root.has("faction") ? new ResourceLocation(this.root.get("faction").getAsString()) : null;

        parseList(this.root, "triggers", triggers);
        parseList(this.root, "conditions", conditions);
        parseList(this.root, "probes", probes);
        parseList(this.root, "actions", actions);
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
}
