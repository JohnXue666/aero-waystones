package com.iris.aerowaystones;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.blay09.mods.waystones.api.Waystone;
import net.blay09.mods.waystones.core.WaystoneManagerImpl;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Persistent list of the Aeronautics structures that have been registered through a waystone.
 *
 * <p>The list is written to {@code <game directory>/config/aeronautics-structures.json}. Every entry
 * contains the structure name together with its Aeronautics structure code, which is the Sable
 * sub-level UUID (the code used by the {@code /sable} commands and shown in game when hovering a
 * structure). The waystone that produced the entry is stored alongside it.</p>
 */
public final class StructureRegistry {
    public enum Change {
        NONE,
        ADDED,
        UPDATED
    }

    private static final StructureRegistry INSTANCE = new StructureRegistry();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final String FILE_NAME = "aeronautics-structures.json";

    private final Map<UUID, StructureEntry> entries = new LinkedHashMap<>();
    private final Map<UUID, UUID> waystoneIndex = new LinkedHashMap<>();

    @Nullable
    private MinecraftServer server;
    @Nullable
    private Path file;
    private boolean dirty;

    private StructureRegistry() {
    }

    public static StructureRegistry get() {
        return INSTANCE;
    }

    @Nullable
    public Path filePath() {
        return file;
    }

    public void onServerStarted(MinecraftServer minecraftServer) {
        server = minecraftServer;
        file = minecraftServer.getWorldPath(LevelResource.ROOT).resolve(FILE_NAME);
        entries.clear();
        waystoneIndex.clear();
        dirty = false;
        if (Files.isRegularFile(file)) {
            load();
        } else {
            // Migrate a list written by an older version (which used the instance config folder).
            Path legacy = FMLPaths.CONFIGDIR.get().resolve(FILE_NAME);
            if (Files.isRegularFile(legacy)) {
                loadFrom(legacy);
            }
            // Create the list right away so the file is easy to find.
            save();
        }
        WaystoneManagerImpl waystoneManager = null;
        try {
            waystoneManager = WaystoneManagerImpl.get(minecraftServer);
        } catch (Throwable t) {
            AeroWaystones.LOGGER.error("Failed to load the waystone database", t);
        }
        StructureSync.setManager(waystoneManager);
        if (waystoneManager != null) {
            StructureSync.reconcileAll(minecraftServer);
        }
        AeroWaystones.LOGGER.info("Aeronautics structure list: {} ({} registered structure(s))",
                file, entries.size());
    }

    public void onServerStopping() {
        saveIfDirty();
        entries.clear();
        waystoneIndex.clear();
        StructureSync.setManager(null);
        server = null;
    }

    @Nullable
    public StructureEntry entry(UUID structureCode) {
        return entries.get(structureCode);
    }

    /**
     * Returns the waystone name that was set while its structure was unloaded and that still has to
     * be forwarded to the structure.
     */
    @Nullable
    public String pendingWaystoneName(UUID waystoneUid) {
        StructureEntry entry = entryOfWaystone(waystoneUid);
        if (entry == null) {
            return null;
        }
        WaystoneRef ref = entry.waystones.get(waystoneUid);
        return ref == null ? null : ref.pendingName;
    }

    @Nullable
    private StructureEntry entryOfWaystone(UUID waystoneUid) {
        UUID structureCode = waystoneIndex.get(waystoneUid);
        return structureCode == null ? null : entries.get(structureCode);
    }

    /**
     * Registers (or refreshes) the structure a waystone is placed on.
     *
     * @param structure     the Aeronautics structure the waystone lives in
     * @param waystone      the waystone
     * @param structureName the effective structure name (may be empty while nothing is named yet)
     */
    public Change register(SubLevel structure, Waystone waystone, String structureName) {
        UUID structureCode = structure.getUniqueId();
        UUID waystoneUid = waystone.getWaystoneUid();
        String waystoneName = StructureSync.clean(waystone.getName().getString());
        if (structureName.isEmpty() && waystoneName.isEmpty()) {
            return Change.NONE;
        }

        Change change = Change.NONE;
        StructureEntry entry = entries.get(structureCode);
        if (entry == null) {
            entry = new StructureEntry(structureCode);
            entries.put(structureCode, entry);
            change = Change.ADDED;
        }

        // A waystone can only belong to one structure: detach it from a previous one.
        UUID previous = waystoneIndex.get(waystoneUid);
        if (previous != null && !previous.equals(structureCode)) {
            StructureEntry old = entries.get(previous);
            if (old != null) {
                old.waystones.remove(waystoneUid);
                if (old.waystones.isEmpty()) {
                    entries.remove(previous);
                }
            }
            change = Change.UPDATED;
        }
        waystoneIndex.put(waystoneUid, structureCode);

        String effectiveName = structureName.isEmpty() ? waystoneName : structureName;
        if (!Objects.equals(entry.structureName, effectiveName)) {
            entry.structureName = effectiveName;
            change = Change.UPDATED;
        }
        String dimension = structure.getLevel().dimension().location().toString();
        if (!Objects.equals(entry.dimension, dimension)) {
            entry.dimension = dimension;
            change = Change.UPDATED;
        }
        if (updatePlot(entry, structure)) {
            change = Change.UPDATED;
        }

        WaystoneRef existing = entry.waystones.get(waystoneUid);
        WaystoneRef fresh = new WaystoneRef(waystoneName, dimension, waystone.getPos(),
                waystone.getOwnerUsername(), waystone.getOwnerUid());
        if (existing != null) {
            fresh.pendingName = existing.pendingName;
        }
        // The pending rename has been applied to the structure once the names match.
        if (fresh.pendingName != null && fresh.pendingName.equals(effectiveName)) {
            fresh.pendingName = null;
        }
        if (existing == null) {
            entry.waystones.put(waystoneUid, fresh);
            if (change == Change.NONE) {
                change = Change.ADDED;
            }
        } else if (!existing.sameAs(fresh)) {
            entry.waystones.put(waystoneUid, fresh);
            if (change == Change.NONE) {
                change = Change.UPDATED;
            }
        }

        if (change != Change.NONE) {
            dirty = true;
        }
        return change;
    }

    /**
     * Remembers a new waystone name even if its structure is currently unloaded, so that the name is
     * forwarded to the structure once it loads again.
     */
    public void noteUnloadedWaystoneName(Waystone waystone) {
        StructureEntry entry = entryOfWaystone(waystone.getWaystoneUid());
        if (entry == null) {
            return;
        }
        WaystoneRef ref = entry.waystones.get(waystone.getWaystoneUid());
        if (ref == null) {
            return;
        }
        String name = StructureSync.clean(waystone.getName().getString());
        if (name.isEmpty()) {
            return;
        }
        if (!name.equals(ref.waystoneName) || !name.equals(ref.pendingName)) {
            ref.waystoneName = name;
            ref.pendingName = name;
            dirty = true;
        }
    }

    public void onWaystoneRemoved(Waystone waystone) {
        UUID waystoneUid = waystone.getWaystoneUid();
        boolean changed = waystoneIndex.remove(waystoneUid) != null;
        for (Iterator<Map.Entry<UUID, StructureEntry>> iterator = entries.entrySet().iterator(); iterator.hasNext(); ) {
            StructureEntry entry = iterator.next().getValue();
            if (entry.waystones.remove(waystoneUid) != null) {
                changed = true;
                if (entry.waystones.isEmpty()) {
                    iterator.remove();
                }
            }
        }
        if (changed) {
            dirty = true;
            saveIfDirty();
        }
    }

    private boolean updatePlot(StructureEntry entry, SubLevel structure) {
        try {
            SubLevelContainer container = SubLevelContainer.getContainer(structure.getLevel());
            if (container == null || structure.getPlot() == null) {
                return false;
            }
            ChunkPos plotPos = structure.getPlot().plotPos;
            int plotX = plotPos.x - container.getOrigin().x;
            int plotZ = plotPos.z - container.getOrigin().y;
            int plotIndex = container.getIndex(plotX, plotZ);
            if (entry.plotX == plotX && entry.plotZ == plotZ && entry.plotIndex == plotIndex) {
                return false;
            }
            entry.plotX = plotX;
            entry.plotZ = plotZ;
            entry.plotIndex = plotIndex;
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    // ------------------------------------------------------------------
    // persistence
    // ------------------------------------------------------------------

    public void saveIfDirty() {
        if (!dirty) {
            return;
        }
        dirty = false;
        save();
    }

    public void save() {
        Path target = file;
        if (target == null) {
            return;
        }
        try {
            JsonObject root = new JsonObject();
            root.addProperty("mod", AeroWaystones.MOD_ID);
            root.addProperty("description",
                    "Aeronautics structures registered through waystones. structureCode is the Sable sub-level UUID of the structure.");
            root.addProperty("updatedAt", Instant.now().toString());
            JsonArray structures = new JsonArray();
            List<StructureEntry> sorted = new ArrayList<>(entries.values());
            sorted.sort(Comparator.comparing(entry -> entry.structureName == null ? "" : entry.structureName));
            for (StructureEntry entry : sorted) {
                structures.add(entry.toJson());
            }
            root.add("structureCount", new com.google.gson.JsonPrimitive(structures.size()));
            root.add("structures", structures);

            Files.createDirectories(target.getParent());
            Path temporary = target.resolveSibling(target.getFileName() + ".tmp");
            Files.writeString(temporary, GSON.toJson(root), StandardCharsets.UTF_8);
            try {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | RuntimeException e) {
            AeroWaystones.LOGGER.error("Failed to write the Aeronautics structure list to {}", target, e);
        }
    }

    private void load() {
        loadFrom(file);
    }

    private void loadFrom(@Nullable Path target) {
        if (target == null || !Files.isRegularFile(target)) {
            return;
        }
        try {
            JsonElement rootElement = JsonParser.parseString(Files.readString(target, StandardCharsets.UTF_8));
            if (!rootElement.isJsonObject()) {
                return;
            }
            JsonElement structuresElement = rootElement.getAsJsonObject().get("structures");
            if (structuresElement == null || !structuresElement.isJsonArray()) {
                return;
            }
            for (JsonElement element : structuresElement.getAsJsonArray()) {
                if (!element.isJsonObject()) {
                    continue;
                }
                StructureEntry entry = StructureEntry.fromJson(element.getAsJsonObject());
                if (entry == null) {
                    continue;
                }
                entries.put(entry.code, entry);
                for (UUID waystoneUid : entry.waystones.keySet()) {
                    waystoneIndex.put(waystoneUid, entry.code);
                }
            }
        } catch (IOException | RuntimeException e) {
            AeroWaystones.LOGGER.warn("Failed to read the Aeronautics structure list from {}", target, e);
        }
    }

    // ------------------------------------------------------------------
    // data model
    // ------------------------------------------------------------------

    public static final class StructureEntry {
        public final UUID code;
        public String structureName = "";
        public String dimension = "";
        public int plotX;
        public int plotZ;
        public int plotIndex = -1;
        public final Map<UUID, WaystoneRef> waystones = new LinkedHashMap<>();

        StructureEntry(UUID code) {
            this.code = code;
        }

        public String waystoneName(UUID waystoneUid) {
            WaystoneRef ref = waystones.get(waystoneUid);
            return ref == null ? "" : ref.waystoneName;
        }

        JsonObject toJson() {
            JsonObject object = new JsonObject();
            object.addProperty("structureName", structureName == null ? "" : structureName);
            object.addProperty("structureCode", code.toString());
            object.addProperty("dimension", dimension == null ? "" : dimension);
            JsonObject plot = new JsonObject();
            plot.addProperty("x", plotX);
            plot.addProperty("z", plotZ);
            plot.addProperty("index", plotIndex);
            object.add("plot", plot);
            JsonArray waystoneArray = new JsonArray();
            for (Map.Entry<UUID, WaystoneRef> entry : waystones.entrySet()) {
                waystoneArray.add(entry.getValue().toJson(entry.getKey()));
            }
            object.add("waystones", waystoneArray);
            return object;
        }

        @Nullable
        static StructureEntry fromJson(JsonObject object) {
            try {
                JsonElement codeElement = object.get("structureCode");
                if (codeElement == null || !codeElement.isJsonPrimitive()) {
                    return null;
                }
                StructureEntry entry = new StructureEntry(UUID.fromString(codeElement.getAsString()));
                JsonElement nameElement = object.get("structureName");
                entry.structureName = nameElement != null && nameElement.isJsonPrimitive() ? nameElement.getAsString() : "";
                JsonElement dimensionElement = object.get("dimension");
                entry.dimension = dimensionElement != null && dimensionElement.isJsonPrimitive() ? dimensionElement.getAsString() : "";
                JsonElement plotElement = object.get("plot");
                if (plotElement != null && plotElement.isJsonObject()) {
                    JsonObject plot = plotElement.getAsJsonObject();
                    entry.plotX = readInt(plot, "x", 0);
                    entry.plotZ = readInt(plot, "z", 0);
                    entry.plotIndex = readInt(plot, "index", -1);
                }
                JsonElement waystonesElement = object.get("waystones");
                if (waystonesElement != null && waystonesElement.isJsonArray()) {
                    for (JsonElement element : waystonesElement.getAsJsonArray()) {
                        if (!element.isJsonObject()) {
                            continue;
                        }
                        JsonElement uidElement = element.getAsJsonObject().get("waystoneUid");
                        if (uidElement == null || !uidElement.isJsonPrimitive()) {
                            continue;
                        }
                        UUID uid = UUID.fromString(uidElement.getAsString());
                        entry.waystones.put(uid, WaystoneRef.fromJson(element.getAsJsonObject()));
                    }
                }
                return entry;
            } catch (RuntimeException e) {
                return null;
            }
        }

        private static int readInt(JsonObject object, String key, int fallback) {
            JsonElement element = object.get(key);
            return element != null && element.isJsonPrimitive() ? element.getAsInt() : fallback;
        }
    }

    public static final class WaystoneRef {
        public String waystoneName = "";
        public String dimension = "";
        public int x;
        public int y;
        public int z;
        @Nullable
        public String ownerName;
        @Nullable
        public UUID ownerUid;
        /** Name set while the structure was unloaded; applied once the structure loads. */
        @Nullable
        public String pendingName;

        WaystoneRef(String waystoneName, String dimension, BlockPos pos, @Nullable String ownerName, @Nullable UUID ownerUid) {
            this.waystoneName = waystoneName;
            this.dimension = dimension;
            this.x = pos.getX();
            this.y = pos.getY();
            this.z = pos.getZ();
            this.ownerName = ownerName;
            this.ownerUid = ownerUid;
        }

        boolean sameAs(WaystoneRef other) {
            return Objects.equals(waystoneName, other.waystoneName)
                    && Objects.equals(dimension, other.dimension)
                    && x == other.x && y == other.y && z == other.z
                    && Objects.equals(ownerName, other.ownerName)
                    && Objects.equals(ownerUid, other.ownerUid)
                    && Objects.equals(pendingName, other.pendingName);
        }

        JsonObject toJson(UUID waystoneUid) {
            JsonObject object = new JsonObject();
            object.addProperty("waystoneUid", waystoneUid.toString());
            object.addProperty("waystoneName", waystoneName == null ? "" : waystoneName);
            object.addProperty("dimension", dimension == null ? "" : dimension);
            JsonArray pos = new JsonArray();
            pos.add(x);
            pos.add(y);
            pos.add(z);
            object.add("pos", pos);
            if (ownerName != null) {
                object.addProperty("owner", ownerName);
            }
            if (ownerUid != null) {
                object.addProperty("ownerUid", ownerUid.toString());
            }
            if (pendingName != null) {
                object.addProperty("pendingName", pendingName);
            }
            return object;
        }

        static WaystoneRef fromJson(JsonObject object) {
            WaystoneRef ref = new WaystoneRef("", "", BlockPos.ZERO, null, null);
            JsonElement nameElement = object.get("waystoneName");
            ref.waystoneName = nameElement != null && nameElement.isJsonPrimitive() ? nameElement.getAsString() : "";
            JsonElement dimensionElement = object.get("dimension");
            ref.dimension = dimensionElement != null && dimensionElement.isJsonPrimitive() ? dimensionElement.getAsString() : "";
            JsonElement posElement = object.get("pos");
            if (posElement != null && posElement.isJsonArray() && posElement.getAsJsonArray().size() >= 3) {
                JsonArray pos = posElement.getAsJsonArray();
                ref.x = pos.get(0).getAsInt();
                ref.y = pos.get(1).getAsInt();
                ref.z = pos.get(2).getAsInt();
            }
            JsonElement ownerElement = object.get("owner");
            if (ownerElement != null && ownerElement.isJsonPrimitive()) {
                ref.ownerName = ownerElement.getAsString();
            }
            JsonElement ownerUidElement = object.get("ownerUid");
            if (ownerUidElement != null && ownerUidElement.isJsonPrimitive()) {
                try {
                    ref.ownerUid = UUID.fromString(ownerUidElement.getAsString());
                } catch (RuntimeException ignored) {
                    ref.ownerUid = null;
                }
            }
            JsonElement pendingElement = object.get("pendingName");
            if (pendingElement != null && pendingElement.isJsonPrimitive()) {
                ref.pendingName = pendingElement.getAsString();
            }
            return ref;
        }
    }
}
