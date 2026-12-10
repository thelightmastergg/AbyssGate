package it.thehonoredsmp.abyssgate;

import com.sk89q.worldedit.EditSession;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.extent.clipboard.BlockArrayClipboard;
import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.extent.clipboard.io.BuiltInClipboardFormat;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormat;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardReader;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardWriter;
import com.sk89q.worldedit.function.operation.Operations;
import com.sk89q.worldedit.function.operation.ForwardExtentCopy;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.CuboidRegion;
import com.sk89q.worldedit.session.ClipboardHolder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Zombie;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public final class AbyssGate extends JavaPlugin implements Listener {
    private File dataDir, backupFile, stateFile;
    private YamlConfiguration state;
    private NamespacedKey shadowWarriorKey;

    // First passage: WorldEdit floor corners are (138,109,268) and (146,109,268).
    // The barrier starts one block above the floor and is 10 blocks high.
    private static final String GATE_WORLD = "DungeonWorld";
    private static final int GATE_MIN_X = 138;
    private static final int GATE_MAX_X = 146;
    private static final int GATE_MIN_Y = 110;
    private static final int GATE_MAX_Y = 119;
    private static final int GATE_Z = 268;

    @Override public void onEnable() {
        dataDir = getDataFolder();
        if (!dataDir.exists()) dataDir.mkdirs();
        backupFile = new File(dataDir, "dungeon-backup.schem");
        stateFile = new File(dataDir, "state.yml");
        state = YamlConfiguration.loadConfiguration(stateFile);
        shadowWarriorKey = new NamespacedKey(this, "room1_shadow_warrior");
        Bukkit.getPluginManager().registerEvents(this, this);
        getLogger().info("AbyssGate ready. WorldEdit schematic helper enabled.");
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length >= 2 && args[0].equalsIgnoreCase("room1")) {
            if (args[1].equalsIgnoreCase("status")) {
                List<String> active = state.getStringList("room1.active-mobs");
                sender.sendMessage("§5[AbyssGate] §7Entrance: §f" + (state.getBoolean("room1.started") ? "in corso" : "in attesa")
                    + " §7| Rank: §f" + state.getString("room1.rank", "E") + " §7| Mob rimasti: §f" + active.size());
                return true;
            }
            if (args[1].equalsIgnoreCase("start")) {
                startRoom1(sender);
                return true;
            }
            sender.sendMessage("§eUsa: /abyssgate room1 <start|room1 <start|status>");
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("status")) {
            sender.sendMessage("§5[AbyssGate] §7Active: §f" + state.getBoolean("active") + " §7| Boss defeated: §f" + state.getBoolean("boss-defeated"));
            return true;
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("gate")) {
            if (!args[1].equalsIgnoreCase("close") && !args[1].equalsIgnoreCase("open")) {
                sender.sendMessage("§eUsa: /abyssgate gate <close|open>");
                return true;
            }
            World gateWorld = Bukkit.getWorld(GATE_WORLD);
            if (gateWorld == null) {
                sender.sendMessage("§c[AbyssGate] Mondo " + GATE_WORLD + " non caricato.");
                return true;
            }
            boolean close = args[1].equalsIgnoreCase("close");
            try {
                setFirstGate(gateWorld, close);
                sender.sendMessage(close
                    ? "§5[AbyssGate] Prima barriera chiusa con vetro viola."
                    : "§a[AbyssGate] Prima barriera aperta.");
            } catch (IllegalStateException ex) {
                sender.sendMessage("§c[AbyssGate] " + ex.getMessage());
            }
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("restore")) {
            try { restore(); sender.sendMessage("§a[AbyssGate] Area ripristinata."); }
            catch (Exception ex) { sender.sendMessage("§c[AbyssGate] Errore: " + ex.getMessage()); getLogger().severe(ex.toString()); }
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("bossdefeated")) {
            state.set("boss-defeated", true); saveState(); sender.sendMessage("§6[AbyssGate] Boss segnato come sconfitto."); return true;
        }
        if (args.length == 6 && args[0].equalsIgnoreCase("spawn")) {
            World world = Bukkit.getWorld(args[1]);
            if (world == null) { sender.sendMessage("§cMondo non trovato: " + args[1]); return true; }
            try {
                int x = Integer.parseInt(args[2]), y = Integer.parseInt(args[3]), z = Integer.parseInt(args[4]);
                String rank = args[5].toUpperCase(Locale.ROOT);
                paste(world, x, y, z, rank);
                sender.sendMessage("§a[AbyssGate] Portale " + rank + " incollato in " + x + " " + y + " " + z + ".");
            } catch (Exception ex) { sender.sendMessage("§c[AbyssGate] Errore: " + ex.getMessage()); getLogger().severe(ex.toString()); }
            return true;
        }
        sender.sendMessage("§eUsa: /abyssgate spawn <mondo> <x> <y> <z> <rank> | gate <close|open> | room1 <start [rank]|room1 <start|status> | restore | bossdefeated | status");
        return true;
    }

    private void startRoom1(CommandSender sender) {
        World world = Bukkit.getWorld(GATE_WORLD);
        if (world == null) {
            sender.sendMessage("§c[AbyssGate] Mondo " + GATE_WORLD + " non caricato.");
            return;
        }
        if (!state.getBoolean("active")) {
            sender.sendMessage("§c[AbyssGate] Non c'è una dungeon attiva. Il grado viene assegnato quando viene generato il portale.");
            return;
        }
        String rank = state.getString("rank", "").toUpperCase(Locale.ROOT);
        int count;
        double health;
        double damage;
        switch (rank) {
            case "E" -> { count = 6; health = 24.0; damage = 5.0; }
            case "D" -> { count = 7; health = 26.0; damage = 5.5; }
            case "C" -> { count = 8; health = 28.0; damage = 6.0; }
            case "B" -> { count = 9; health = 30.0; damage = 6.5; }
            case "A" -> { count = 10; health = 32.0; damage = 7.0; }
            case "S" -> { count = 11; health = 35.0; damage = 7.5; }
            case "SS" -> { count = 12; health = 38.0; damage = 8.0; }
            case "SSS" -> { count = 14; health = 42.0; damage = 9.0; }
            default -> {
                sender.sendMessage("§c[AbyssGate] Rank non valido. Usa E, D, C, B, A, S, SS o SSS.");
                return;
            }
        }

        List<String> previous = state.getStringList("room1.active-mobs");
        if (state.getBoolean("room1.started") && !previous.isEmpty()) {
            sender.sendMessage("§c[AbyssGate] La prima stanza è già attiva. Mob rimasti: " + previous.size());
            return;
        }

        List<Location> spawnLocations = findRoom1SpawnLocations(world, count);
        if (spawnLocations.size() < count) {
            sender.sendMessage("§c[AbyssGate] Non trovo " + count + " punti sicuri nella Entrance. Nessuna modifica eseguita.");
            return;
        }

        try {
            setFirstGate(world, true);
            List<String> activeIds = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                Zombie zombie = world.spawn(spawnLocations.get(i), Zombie.class);
                zombie.setAdult();
                zombie.setCustomName("§5§lShadow Warrior");
                zombie.setCustomNameVisible(true);
                zombie.setPersistent(true);
                zombie.setRemoveWhenFarAway(false);
                zombie.setCanPickupItems(false);
                zombie.setGlowing(true);
                AttributeInstance maxHealth = zombie.getAttribute(Attribute.MAX_HEALTH);
                if (maxHealth != null) {
                    maxHealth.setBaseValue(health);
                    zombie.setHealth(health);
                }
                AttributeInstance attack = zombie.getAttribute(Attribute.ATTACK_DAMAGE);
                if (attack != null) attack.setBaseValue(damage);
                AttributeInstance speed = zombie.getAttribute(Attribute.MOVEMENT_SPEED);
                if (speed != null) speed.setBaseValue(0.25);
                EntityEquipment equipment = zombie.getEquipment();
                if (equipment != null) {
                    equipment.setHelmet(new ItemStack(Material.IRON_HELMET));
                    equipment.setChestplate(new ItemStack(Material.IRON_CHESTPLATE));
                    equipment.setLeggings(new ItemStack(Material.IRON_LEGGINGS));
                    equipment.setBoots(new ItemStack(Material.IRON_BOOTS));
                    equipment.setItemInMainHand(new ItemStack(Material.IRON_SWORD));
                    equipment.setHelmetDropChance(0.0f);
                    equipment.setChestplateDropChance(0.0f);
                    equipment.setLeggingsDropChance(0.0f);
                    equipment.setBootsDropChance(0.0f);
                    equipment.setItemInMainHandDropChance(0.0f);
                }
                zombie.getPersistentDataContainer().set(shadowWarriorKey, PersistentDataType.BYTE, (byte) 1);
                activeIds.add(zombie.getUniqueId().toString());
            }
            state.set("room1.active-mobs", activeIds);
            state.set("room1.rank", rank);
            state.set("room1.started", true);
            saveState();
            sender.sendMessage("§5[AbyssGate] §dEntrance avviata! §f" + count + " Shadow Warriors §d(rank " + rank + ").");
            sender.sendMessage("§7La barriera viola si aprirà quando saranno sconfitti tutti.");
        } catch (Exception ex) {
            sender.sendMessage("§c[AbyssGate] Errore durante l'avvio: " + ex.getMessage());
            getLogger().severe(ex.toString());
        }
    }

    private List<Location> findRoom1SpawnLocations(World world, int count) {
        List<Location> locations = new ArrayList<>();
        int centerX = 142;
        int centerZ = 291;
        for (int radius = 0; radius <= 11 && locations.size() < count; radius += 2) {
            for (int dx = -radius; dx <= radius && locations.size() < count; dx += 2) {
                for (int dz = -radius; dz <= radius && locations.size() < count; dz += 2) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius || dx * dx + dz * dz > 121) continue;
                    for (int y = 109; y <= 116; y++) {
                        if (world.getBlockAt(centerX + dx, y - 1, centerZ + dz).getType().isSolid()
                            && world.getBlockAt(centerX + dx, y, centerZ + dz).isPassable()
                            && world.getBlockAt(centerX + dx, y + 1, centerZ + dz).isPassable()) {
                            locations.add(new Location(world, centerX + dx + 0.5, y, centerZ + dz + 0.5));
                            break;
                        }
                    }
                    if (locations.size() >= count) break;
                }
            }
        }
        return locations;
    }

    @EventHandler
    public void onShadowWarriorDeath(EntityDeathEvent event) {
        if (!event.getEntity().getPersistentDataContainer().has(shadowWarriorKey, PersistentDataType.BYTE)) return;
        List<String> active = state.getStringList("room1.active-mobs");
        active.remove(event.getEntity().getUniqueId().toString());
        state.set("room1.active-mobs", active);
        saveState();
        if (!active.isEmpty() || !state.getBoolean("room1.started")) return;

        World world = Bukkit.getWorld(GATE_WORLD);
        if (world != null) {
            try {
                setFirstGate(world, false);
                state.set("room1.started", false);
                saveState();
                for (org.bukkit.entity.Player player : world.getPlayers()) {
                    player.sendMessage("§a§lENTRANCE COMPLETATA! §7La barriera viola si è aperta.");
                }
            } catch (Exception ex) {
                getLogger().severe("Could not open Entrance gate after the wave: " + ex);
            }
        }
    }

    private void setFirstGate(World world, boolean close) {
        if (close) {
            // Safety check: never overwrite the dungeon walls or decorations.
            for (int x = GATE_MIN_X; x <= GATE_MAX_X; x++) {
                for (int y = GATE_MIN_Y; y <= GATE_MAX_Y; y++) {
                    Material type = world.getBlockAt(x, y, GATE_Z).getType();
                    if (type != Material.AIR && type != Material.PURPLE_STAINED_GLASS) {
                        throw new IllegalStateException("Blocco non vuoto trovato a " + x + " " + y + " " + GATE_Z
                            + " (" + type + "). Non ho modificato nulla.");
                    }
                }
            }
            for (int x = GATE_MIN_X; x <= GATE_MAX_X; x++) {
                for (int y = GATE_MIN_Y; y <= GATE_MAX_Y; y++) {
                    world.getBlockAt(x, y, GATE_Z).setType(Material.PURPLE_STAINED_GLASS, false);
                }
            }
            state.set("first-gate-closed", true);
        } else {
            for (int x = GATE_MIN_X; x <= GATE_MAX_X; x++) {
                for (int y = GATE_MIN_Y; y <= GATE_MAX_Y; y++) {
                    if (world.getBlockAt(x, y, GATE_Z).getType() == Material.PURPLE_STAINED_GLASS) {
                        world.getBlockAt(x, y, GATE_Z).setType(Material.AIR, false);
                    }
                }
            }
            state.set("first-gate-closed", false);
        }
        saveState();
    }

    private Clipboard readSchematic(File file) throws Exception {
        ClipboardFormat format = BuiltInClipboardFormat.SPONGE_SCHEMATIC;
        try (ClipboardReader reader = format.getReader(new FileInputStream(file))) { return reader.read(); }
    }

    private Material glassForRank(String rank) {
        return switch (rank) {
            case "E" -> Material.LIME_STAINED_GLASS;
            case "D" -> Material.BLUE_STAINED_GLASS;
            case "C" -> Material.LIGHT_BLUE_STAINED_GLASS;
            case "B" -> Material.PURPLE_STAINED_GLASS;
            case "A" -> Material.RED_STAINED_GLASS;
            case "S" -> Material.YELLOW_STAINED_GLASS;
            case "SS" -> Material.RED_STAINED_GLASS;
            case "SSS" -> Material.BLACK_STAINED_GLASS;
            default -> Material.LIME_STAINED_GLASS;
        };
    }

    // Portal aperture in SkullNPv12-63.schem.
    private void placeColoredCore(World world, int x, int y, int z, String rank) {
        Material glass = glassForRank(rank);
        for (int dx = 0; dx < 13; dx++) {
            for (int dy = 0; dy < 21; dy++) {
                Material block = glass;
                if (rank.equals("SSS")) {
                    boolean edge = dx == 0 || dx == 12 || dy == 0 || dy == 20;
                    block = edge ? Material.RED_STAINED_GLASS : Material.BLACK_STAINED_GLASS;
                }
                world.getBlockAt(x + 30 + dx, y + 4 + dy, z + 30).setType(block, false);
            }
        }
    }

    private void paste(World world, int x, int y, int z, String rank) throws Exception {
        File schematicFile = new File(Bukkit.getWorldContainer(), "plugins/WorldEdit/schematics/SkullNPv12-63.schem");
        if (!backupFile.exists()) {
            Clipboard source = readSchematic(schematicFile);
            BlockVector3 min = BlockVector3.at(x, y, z);
            BlockVector3 max = min.add(source.getDimensions()).subtract(BlockVector3.ONE);
            CuboidRegion region = new CuboidRegion(BukkitAdapter.adapt(world), min, max);
            BlockArrayClipboard backup = new BlockArrayClipboard(region);
            backup.setOrigin(min);
            try (EditSession edit = WorldEdit.getInstance().newEditSession(BukkitAdapter.adapt(world))) {
                ForwardExtentCopy copy = new ForwardExtentCopy(edit, region, backup, min);
                Operations.complete(copy);
            }
            File parent = backupFile.getParentFile(); if (!parent.exists()) parent.mkdirs();
            try (ClipboardWriter writer = BuiltInClipboardFormat.SPONGE_SCHEMATIC.getWriter(new FileOutputStream(backupFile))) { writer.write(backup); }
        }
        Clipboard schematic = readSchematic(schematicFile);
        try (EditSession edit = WorldEdit.getInstance().newEditSession(BukkitAdapter.adapt(world))) {
            Operations.complete(new ClipboardHolder(schematic).createPaste(edit).to(BlockVector3.at(x, y, z)).ignoreAirBlocks(false).build());
        }
        placeColoredCore(world, x, y, z, rank);
        state.set("active", true); state.set("boss-defeated", false); state.set("world", world.getName());
        state.set("x", x); state.set("y", y); state.set("z", z); state.set("rank", rank); saveState();
    }

    private void restore() throws Exception {
        if (!backupFile.exists()) throw new IllegalStateException("Backup non trovato: impossibile ripristinare.");
        String worldName = state.getString("world");
        World world = Bukkit.getWorld(worldName);
        if (world == null) throw new IllegalStateException("Mondo salvato non caricato: " + worldName);
        Clipboard backup = readSchematic(backupFile);
        try (EditSession edit = WorldEdit.getInstance().newEditSession(BukkitAdapter.adapt(world))) {
            Operations.complete(new ClipboardHolder(backup).createPaste(edit).to(backup.getOrigin()).ignoreAirBlocks(false).build());
        }
        backupFile.delete(); state.set("active", false); state.set("boss-defeated", false); state.set("world", null); saveState();
    }

    private void saveState() { try { state.save(stateFile); } catch (Exception e) { getLogger().severe("Could not save state: " + e.getMessage()); } }
}
