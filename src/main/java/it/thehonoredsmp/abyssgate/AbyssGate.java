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

    private void paste(World world, int x, int y, int z, String rank) throws Exception {
        if (!backupFile.exists()) {
            Clipboard source = readSchematic(new File(Bukkit.getWorldContainer(), "plugins/WorldEdit/schematics/SkullNPv12-63.schem"));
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
        Clipboard schematic = readSchematic(new File(Bukkit.getWorldContainer(), "plugins/WorldEdit/schematics/SkullNPv12-63.schem"));
        try (EditSession edit = WorldEdit.getInstance().newEditSession(BukkitAdapter.adapt(world))) {
            Operations.complete(new ClipboardHolder(schematic).createPaste(edit).to(BlockVector3.at(x, y, z)).ignoreAirBlocks(false).build());
        }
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