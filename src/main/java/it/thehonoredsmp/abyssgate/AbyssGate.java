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
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.Locale;

public final class AbyssGate extends JavaPlugin {
    private File dataDir, backupFile, stateFile;
    private YamlConfiguration state;

    @Override public void onEnable() {
        dataDir = getDataFolder();
        if (!dataDir.exists()) dataDir.mkdirs();
        backupFile = new File(dataDir, "dungeon-backup.schem");
        stateFile = new File(dataDir, "state.yml");
        state = YamlConfiguration.loadConfiguration(stateFile);
        getLogger().info("AbyssGate ready. WorldEdit schematic helper enabled.");
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 1 && args[0].equalsIgnoreCase("status")) {
            sender.sendMessage("§5[AbyssGate] §7Active: §f" + state.getBoolean("active") + " §7| Boss defeated: §f" + state.getBoolean("boss-defeated"));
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
        sender.sendMessage("§eUsa: /abyssgate spawn <mondo> <x> <y> <z> <rank> | restore | bossdefeated | status");
        return true;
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

    // Apertura reale rilevata nella schematic SkullNPv12-63.schem:
    // cornice di ossidiana a Z=30, con interno X=30..42 e Y=4..24.
    // SSS usa vetro nero con bordo rosso.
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