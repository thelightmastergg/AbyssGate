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
import org.bukkit.boss.BossBar;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Witch;
import org.bukkit.entity.Evoker;
import org.bukkit.entity.Vindicator;
import org.bukkit.entity.WitherSkeleton;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Zombie;
import org.bukkit.entity.Skeleton;
import org.bukkit.entity.Husk;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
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
import java.util.concurrent.ThreadLocalRandom;
import java.util.Set;
import java.util.HashSet;

public final class AbyssGate extends JavaPlugin implements Listener {
    private File dataDir, backupFile, stateFile;
    private YamlConfiguration state;
    private NamespacedKey shadowWarriorKey, room2MobKey, room3MobKey, room4MobKey, monarchKey;
    private BossBar monarchBar;
    private UUID monarchId;
    private NamespacedKey portalRewardKey;
    private static final long DUNGEON_DURATION_MILLIS = 4L * 60L * 60L * 1000L;

    // First passage: WorldEdit floor corners are (138,109,268) and (146,109,268).
    // The barrier starts one block above the floor and is 10 blocks high.
    private static final String GATE_WORLD = "DungeonWorld";
    private static final int GATE_MIN_X = 138;
    private static final int GATE_MAX_X = 146;
    private static final int GATE_MIN_Y = 110;
    private static final int GATE_MAX_Y = 119;
    private static final int GATE_Z = 268;

    // Catacombs -> Abyss Shrine doorway, selected by the owner:
    // x=117, y=110..119, z=215..225.
    private static final int GATE2_X = 117;
    private static final int GATE2_MIN_Y = 110;
    private static final int GATE2_MAX_Y = 119;
    private static final int GATE2_MIN_Z = 215;
    private static final int GATE2_MAX_Z = 225;

    @Override public void onEnable() {
        dataDir = getDataFolder();
        if (!dataDir.exists()) dataDir.mkdirs();
        backupFile = new File(dataDir, "dungeon-backup.schem");
        stateFile = new File(dataDir, "state.yml");
        state = YamlConfiguration.loadConfiguration(stateFile);
        String savedBackup = state.getString("backup-file");
        if (savedBackup != null && !savedBackup.isBlank()) backupFile = new File(dataDir, savedBackup);
        shadowWarriorKey = new NamespacedKey(this, "room1_shadow_warrior");
        room2MobKey = new NamespacedKey(this, "room2_shadow_mob");
        room3MobKey = new NamespacedKey(this, "room3_shadow_mob");
        room4MobKey = new NamespacedKey(this, "room4_shadow_mob");
        monarchKey = new NamespacedKey(this, "shadow_monarch");
        portalRewardKey = new NamespacedKey(this, "abyss_rank_reward");
        if (getCommand("rankup") != null) getCommand("rankup").setExecutor(new RankUpCommand(this, portalRewardKey));
        startMonarchBarTask();
        Bukkit.getPluginManager().registerEvents(this, this);
        // Absolute wall-clock expiry: downtime is included, not paused.
        Bukkit.getScheduler().runTaskLater(this, () -> {
            checkDungeonExpiry();
            checkAutoPortal();
        }, 40L);
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            checkDungeonExpiry();
            checkAutoPortal();
        }, 1200L, 1200L);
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
        if (args.length >= 2 && args[0].equalsIgnoreCase("room2")) {
            if (args[1].equalsIgnoreCase("status")) {
                List<String> active = state.getStringList("room2.active-mobs");
                sender.sendMessage("§5[AbyssGate] §7Catacombs: §f" + (state.getBoolean("room2.started") ? "in corso" : "in attesa")
                    + " §7| Rank: §f" + state.getString("room2.rank", state.getString("rank", "E")) + " §7| Mob rimasti: §f" + active.size());
                return true;
            }
            if (args[1].equalsIgnoreCase("start")) {
                startRoom2(sender);
                return true;
            }
            sender.sendMessage("§eUsa: /abyssgate room2 <start|status>");
            return true;
        }
        if (args.length >= 2 && args[0].equalsIgnoreCase("room3")) {
            if (args[1].equalsIgnoreCase("status")) { showRoomStatus(sender, "room3", "Abyss Shrine"); return true; }
            if (args[1].equalsIgnoreCase("start")) { startWaveRoom(sender, 3); return true; }
        }
        if (args.length >= 2 && args[0].equalsIgnoreCase("room4")) {
            if (args[1].equalsIgnoreCase("status")) { showRoomStatus(sender, "room4", "Guardian Hall"); return true; }
            if (args[1].equalsIgnoreCase("start")) { startWaveRoom(sender, 4); return true; }
        }
        if (args.length >= 2 && args[0].equalsIgnoreCase("boss")) {
            if (args[1].equalsIgnoreCase("status")) { sender.sendMessage("§5[AbyssGate] §7Shadow Monarch: §f" + (state.getBoolean("boss.started") ? "attivo" : "in attesa") + " §7| Sconfitto: §f" + state.getBoolean("boss-defeated")); return true; }
            if (args[1].equalsIgnoreCase("start")) { startMonarch(sender); return true; }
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


    private void showRoomStatus(CommandSender sender, String key, String name) {
        List<String> mobs = state.getStringList(key + ".active-mobs");
        sender.sendMessage("§5[AbyssGate] §7" + name + ": §f" + (state.getBoolean(key + ".started") ? "in corso" : "in attesa") + " §7| Mob rimasti: §f" + mobs.size());
    }

    private void startWaveRoom(CommandSender sender, int room) {
        String key = "room" + room;
        World world = Bukkit.getWorld(GATE_WORLD);
        if (world == null || !state.getBoolean("active")) { sender.sendMessage("§c[AbyssGate] Dungeon non attiva o mondo non caricato."); return; }
        String rank = state.getString("rank", "E").toUpperCase(Locale.ROOT);
        int count = switch (rank) { case "E" -> 8; case "D" -> 10; case "C" -> 12; case "B" -> 14; case "A" -> 16; case "S" -> 18; case "SS" -> 20; case "SSS" -> 22; default -> 0; };
        if (count == 0) { sender.sendMessage("§c[AbyssGate] Rank non valido."); return; }
        List<String> old = state.getStringList(key + ".active-mobs");
        if (state.getBoolean(key + ".started") && !old.isEmpty()) { sender.sendMessage("§c[AbyssGate] Stanza già attiva. Mob rimasti: " + old.size()); return; }
        int cx = 73, cz = room == 3 ? 221 : 146;
        List<Location> spots = findSafeSpots(world, cx, cz, room == 3 ? 12 : 14, count);
        if (spots.size() < count) { sender.sendMessage("§c[AbyssGate] Punti sicuri insufficienti nella stanza. Nessuna modifica eseguita."); return; }
        try {
            if (room == 3) setGatePlane(world,67,77,192,192,true,"terza"); else setGatePlane(world,101,101,140,150,true,"quarta");
            List<String> ids = new ArrayList<>();
            double hp = 28 + count * 1.5;
            for (int i=0;i<count;i++) {
                LivingEntity mob;
                if (room == 3) mob = (i % 3 == 0) ? world.spawn(spots.get(i), Evoker.class) : world.spawn(spots.get(i), Witch.class);
                else mob = (i % 3 == 0) ? world.spawn(spots.get(i), WitherSkeleton.class) : world.spawn(spots.get(i), Vindicator.class);
                mob.setCustomName(room == 3 ? (i % 3 == 0 ? "§5§lShadow Mage" : "§d§lAbyss Witch") : (i % 3 == 0 ? "§8§lDark Knight" : "§c§lGuardian"));
                mob.setCustomNameVisible(true); mob.setPersistent(true); mob.setRemoveWhenFarAway(false); mob.setGlowing(true);
                AttributeInstance max = mob.getAttribute(Attribute.MAX_HEALTH);
                if (max != null) { max.setBaseValue(hp); mob.setHealth(hp); }
                AttributeInstance attack = mob.getAttribute(Attribute.ATTACK_DAMAGE);
                if (attack != null) attack.setBaseValue(room == 3 ? 6.0 : 7.0);
                mob.getPersistentDataContainer().set(room == 3 ? room3MobKey : room4MobKey, PersistentDataType.BYTE, (byte)1);
                ids.add(mob.getUniqueId().toString());
            }
            state.set(key + ".active-mobs", ids); state.set(key + ".started", true); state.set(key + ".rank", rank); saveState();
            sender.sendMessage("§5[AbyssGate] §d" + (room == 3 ? "Abyss Shrine" : "Guardian Hall") + " avviata! §f" + count + " mob §d(rank " + rank + ").");
        } catch (Exception ex) { sender.sendMessage("§c[AbyssGate] Errore: " + ex.getMessage()); getLogger().severe(ex.toString()); }
    }

    private List<Location> findSafeSpots(World world, int cx, int cz, int radius, int count) {
        List<Location> out = new ArrayList<>();
        for (int r=0; r<=radius && out.size()<count; r+=2) for (int dx=-r; dx<=r && out.size()<count; dx+=2) for (int dz=-r; dz<=r && out.size()<count; dz+=2) {
            if (Math.max(Math.abs(dx),Math.abs(dz)) != r || dx*dx+dz*dz > radius*radius) continue;
            for (int y=109; y<=130; y++) if (world.getBlockAt(cx+dx,y-1,cz+dz).getType().isSolid() && world.getBlockAt(cx+dx,y,cz+dz).isPassable() && world.getBlockAt(cx+dx,y+1,cz+dz).isPassable()) {
                out.add(new Location(world,cx+dx+0.5,y,cz+dz+0.5)); break;
            }
        }
        return out;
    }

    private void setGatePlane(World w,int minX,int maxX,int minZ,int maxZ,boolean close,String label) {
        if (close) for(int x=minX;x<=maxX;x++) for(int z=minZ;z<=maxZ;z++) for(int y=110;y<=119;y++) {
            Material m=w.getBlockAt(x,y,z).getType();
            if(m!=Material.AIR && m!=Material.PURPLE_STAINED_GLASS) throw new IllegalStateException("Blocco non vuoto alla barriera "+label+" ("+x+" "+y+" "+z+": "+m+").");
        }
        for(int x=minX;x<=maxX;x++) for(int z=minZ;z<=maxZ;z++) for(int y=110;y<=119;y++) {
            if(close) w.getBlockAt(x,y,z).setType(Material.PURPLE_STAINED_GLASS,false);
            else if(w.getBlockAt(x,y,z).getType()==Material.PURPLE_STAINED_GLASS) w.getBlockAt(x,y,z).setType(Material.AIR,false);
        }
    }

    private void startMonarch(CommandSender sender) {
        World w=Bukkit.getWorld(GATE_WORLD);
        if(w==null || !state.getBoolean("active")) { sender.sendMessage("§c[AbyssGate] Dungeon non attiva o mondo non caricato."); return; }
        if(state.getBoolean("boss-defeated")) { sender.sendMessage("§c[AbyssGate] Il Shadow Monarch è già stato sconfitto."); return; }
        if(state.getBoolean("boss.started")) { sender.sendMessage("§c[AbyssGate] Il boss è già attivo."); return; }
        String rank=state.getString("rank","E").toUpperCase(Locale.ROOT);
        int armyCount=switch(rank){case "E"->12;case "D"->16;case "C"->20;case "B"->24;case "A"->28;case "S"->32;case "SS"->36;case "SSS"->40;default->0;};
        if(armyCount==0){sender.sendMessage("§c[AbyssGate] Rank non valido.");return;}
        List<Location> spots=findSafeSpots(w,168,145,30,armyCount+1);
        if(spots.size()<armyCount+1) { sender.sendMessage("§c[AbyssGate] Non trovo abbastanza punti sicuri nella Throne Room: servono "+(armyCount+1)+". Nessuno spawn eseguito."); return; }
        double hp=switch(rank){case "E"->350;case "D"->500;case "C"->700;case "B"->950;case "A"->1250;case "S"->1700;case "SS"->2300;case "SSS"->3200;default->500;};
        WitherSkeleton boss=w.spawn(spots.get(0),WitherSkeleton.class);
        boss.setCustomName("§4§lSHADOW MONARCH"); boss.setCustomNameVisible(true); boss.setPersistent(true); boss.setRemoveWhenFarAway(false); boss.setGlowing(true);
        AttributeInstance max=boss.getAttribute(Attribute.MAX_HEALTH); if(max!=null){max.setBaseValue(hp);boss.setHealth(hp);}
        AttributeInstance attack=boss.getAttribute(Attribute.ATTACK_DAMAGE); if(attack!=null) attack.setBaseValue(12.0);
        EntityEquipment eq=boss.getEquipment(); if(eq!=null){eq.setHelmet(new ItemStack(Material.NETHERITE_HELMET));eq.setChestplate(new ItemStack(Material.NETHERITE_CHESTPLATE));eq.setLeggings(new ItemStack(Material.NETHERITE_LEGGINGS));eq.setBoots(new ItemStack(Material.NETHERITE_BOOTS));eq.setItemInMainHand(new ItemStack(Material.NETHERITE_SWORD));eq.setHelmetDropChance(0);eq.setChestplateDropChance(0);eq.setLeggingsDropChance(0);eq.setBootsDropChance(0);eq.setItemInMainHandDropChance(0);}
        boss.getPersistentDataContainer().set(monarchKey,PersistentDataType.BYTE,(byte)1);
        monarchId=boss.getUniqueId();
        int spawned=0;
        for(int i=0;i<armyCount;i++){
            Location loc=spots.get(i+1);
            int type=i%7;
            LivingEntity mob;
            String name;
            switch(type){
                case 0 -> { Zombie m=w.spawn(loc,Zombie.class); m.setAdult(); name="§5§lShadow Warrior"; mob=m; equipMob(m,Material.IRON_HELMET,Material.IRON_CHESTPLATE,Material.IRON_SWORD); }
                case 1 -> { Skeleton m=w.spawn(loc,Skeleton.class); name="§5§lShadow Archer"; mob=m; equipMob(m,Material.CHAINMAIL_HELMET,Material.CHAINMAIL_CHESTPLATE,Material.BOW); }
                case 2 -> { Husk m=w.spawn(loc,Husk.class); name="§8§lShadow Assassin"; mob=m; equipMob(m,Material.CHAINMAIL_HELMET,Material.CHAINMAIL_CHESTPLATE,Material.IRON_SWORD); }
                case 3 -> { Evoker m=w.spawn(loc,Evoker.class); name="§5§lShadow Mage"; mob=m; }
                case 4 -> { Witch m=w.spawn(loc,Witch.class); name="§d§lAbyss Witch"; mob=m; }
                case 5 -> { WitherSkeleton m=w.spawn(loc,WitherSkeleton.class); name="§8§lDark Knight"; mob=m; equipMob(m,Material.IRON_HELMET,Material.IRON_CHESTPLATE,Material.IRON_SWORD); }
                default -> { Vindicator m=w.spawn(loc,Vindicator.class); name="§c§lGuardian"; mob=m; }
            }
            mob.setCustomName(name); mob.setCustomNameVisible(true); mob.setPersistent(true); mob.setRemoveWhenFarAway(false); mob.setGlowing(true);
            double mobHp=28.0+rankPower(rank)*5.0;
            AttributeInstance mobMax=mob.getAttribute(Attribute.MAX_HEALTH); if(mobMax!=null){mobMax.setBaseValue(mobHp);mob.setHealth(mobHp);}
            AttributeInstance mobAttack=mob.getAttribute(Attribute.ATTACK_DAMAGE); if(mobAttack!=null)mobAttack.setBaseValue(5.0+rankPower(rank)*0.8);
            spawned++;
        }
        state.set("boss.uuid",monarchId.toString()); state.set("boss.started",true); state.set("boss.army-count",spawned); saveState();
        monarchBar=Bukkit.createBossBar("§4§lSHADOW MONARCH §7- Rank "+rank,BarColor.PURPLE,BarStyle.SEGMENTED_10);
        sender.sendMessage("§4§lIL SHADOW MONARCH SI È RISVEGLIATO!");
        sender.sendMessage("§5§l"+spawned+" GUERRIERI DELL'OMBRA §7sono apparsi insieme al boss nella Throne Room!");
    }

    private ItemStack createRankReward(String rank) {
        Material material;
        String name;
        String rarity;
        String color;
        switch (rank) {
            case "E" -> { material = Material.AMETHYST_SHARD; name = "Pietra dell'Ombra"; rarity = "COMUNE"; color = "§7"; }
            case "D" -> { material = Material.PRISMARINE_CRYSTALS; name = "Sigillo Maledetto"; rarity = "NON COMUNE"; color = "§a"; }
            case "C" -> { material = Material.ECHO_SHARD; name = "Anima Cristallizzata"; rarity = "RARO"; color = "§9"; }
            case "B" -> { material = Material.ENDER_EYE; name = "Occhio Dimensionale"; rarity = "EPICO"; color = "§b"; }
            case "A" -> { material = Material.AMETHYST_CLUSTER; name = "Corona del Sovrano"; rarity = "EPICO"; color = "§5"; }
            case "S" -> { material = Material.NETHER_STAR; name = "Reliquia del Trono"; rarity = "LEGGENDARIO"; color = "§6"; }
            case "SS" -> { material = Material.DRAGON_BREATH; name = "Cuore dell'Abisso"; rarity = "MITICO"; color = "§c"; }
            case "SSS" -> { material = Material.HEART_OF_THE_SEA; name = "Cuore del Monarca delle Ombre"; rarity = "TRASCENDENTE"; color = "§5"; }
            default -> { material = Material.AMETHYST_SHARD; name = "Pietra dell'Ombra"; rarity = "COMUNE"; color = "§7"; }
        }
        ItemStack item = new ItemStack(material, 1);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(color + "§l" + name);
            List<String> lore = new ArrayList<>();
            lore.add("§7Reliquia ottenuta dal boss finale");
            lore.add("§7Grado dungeon: " + color + "§l" + rank);
            lore.add("§7Rarità: " + color + rarity);
            if (rank.equals("SSS")) {
                lore.add("§5§lESCLUSIVA THE HONORED ONE");
                lore.add("§dIl cuore autentico del Monarca delle Ombre.");
            } else {
                lore.add("§8Reliquia unica di AbyssGate.");
            }
            meta.setLore(lore);
            meta.setItemModel(new NamespacedKey("thehonoredsmp", "relic_" + rank.toLowerCase(Locale.ROOT)));
            meta.getPersistentDataContainer().set(portalRewardKey, PersistentDataType.STRING, rank);
            item.setItemMeta(meta);
        }
        return item;
    }

    private int rankPower(String rank){
        return switch(rank){case "E"->1;case "D"->2;case "C"->3;case "B"->4;case "A"->5;case "S"->6;case "SS"->7;case "SSS"->8;default->1;};
    }

    private void equipMob(LivingEntity mob,Material helmet,Material chest,Material weapon){
        EntityEquipment eq=mob.getEquipment();
        if(eq==null)return;
        eq.setHelmet(new ItemStack(helmet)); eq.setChestplate(new ItemStack(chest));
        if(weapon==Material.BOW)eq.setItemInMainHand(new ItemStack(Material.BOW));
        else eq.setItemInMainHand(new ItemStack(weapon));
        eq.setHelmetDropChance(0f);eq.setChestplateDropChance(0f);eq.setItemInMainHandDropChance(0f);
    }

    private void startMonarchBarTask() {
        new BukkitRunnable(){ public void run(){
            if(monarchBar==null || monarchId==null) return;
            Entity e=Bukkit.getEntity(monarchId);
            if(!(e instanceof LivingEntity boss) || !boss.isValid()){ monarchBar.removeAll(); return; }
            AttributeInstance a=boss.getAttribute(Attribute.MAX_HEALTH);
            double max=a==null?boss.getHealth():a.getValue();
            monarchBar.setProgress(Math.max(0.0,Math.min(1.0,boss.getHealth()/max)));
            for(World world:Bukkit.getWorlds()) for(org.bukkit.entity.Player p:world.getPlayers()) {
                boolean inside=world.getName().equals(GATE_WORLD) && p.getLocation().distanceSquared(boss.getLocation())<=48*48;
                if(inside) monarchBar.addPlayer(p); else monarchBar.removePlayer(p);
            }
        }}.runTaskTimer(this,20L,20L);
    }

    @EventHandler public void onFinalRoomMobDeath(EntityDeathEvent event) {
        Entity dead=event.getEntity();
        String room=null;
        if(dead.getPersistentDataContainer().has(room3MobKey,PersistentDataType.BYTE)) room="room3";
        else if(dead.getPersistentDataContainer().has(room4MobKey,PersistentDataType.BYTE)) room="room4";
        else if(dead.getPersistentDataContainer().has(monarchKey,PersistentDataType.BYTE)
            || (dead.getCustomName() != null && dead.getCustomName().contains("SHADOW MONARCH"))){
            if (state.getBoolean("boss-defeated")) return;
            String rank = state.getString("rank", "E").toUpperCase(Locale.ROOT);
            state.set("boss.started",false); state.set("boss.completed",true); state.set("boss-defeated",true); saveState();
            if(monarchBar!=null) monarchBar.removeAll();
            ItemStack reward = createRankReward(rank);
            event.getDrops().add(reward);
            Bukkit.broadcastMessage("§6§lSHADOW MONARCH SCONFITTO! §7Dungeon rank §f" + rank + "§7: ha lasciato §r" + reward.getItemMeta().getDisplayName() + "§7!");
            for (org.bukkit.entity.Player p : dead.getWorld().getPlayers()) {
                p.sendTitle("§6§lBOSS SCONFITTO", "§eHai ottenuto: " + reward.getItemMeta().getDisplayName(), 10, 70, 20);
            }
            return;
        }
        if(room==null)return;
        List<String> active=state.getStringList(room+".active-mobs"); active.remove(dead.getUniqueId().toString()); state.set(room+".active-mobs",active); saveState();
        if(!active.isEmpty() || !state.getBoolean(room+".started"))return;
        World w=Bukkit.getWorld(GATE_WORLD); if(w!=null) {
            if(room.equals("room3")) setGatePlane(w,67,77,192,192,false,"terza"); else setGatePlane(w,101,101,140,150,false,"quarta");
            state.set(room+".started",false); state.set(room+".completed",true); saveState();
            for(org.bukkit.entity.Player p:w.getPlayers()) p.sendMessage("§a§lSTANZA "+(room.equals("room3")?"3":"4")+" COMPLETATA! §7La barriera si è aperta.");
        }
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
    public void onRoom2MobDeath(EntityDeathEvent event) {
        if (!event.getEntity().getPersistentDataContainer().has(room2MobKey, PersistentDataType.BYTE)) return;
        List<String> active = state.getStringList("room2.active-mobs");
        active.remove(event.getEntity().getUniqueId().toString());
        state.set("room2.active-mobs", active);
        saveState();
        if (!active.isEmpty() || !state.getBoolean("room2.started")) return;
        World world = Bukkit.getWorld(GATE_WORLD);
        if (world != null) {
            try {
                setSecondGate(world, false);
                state.set("room2.started", false);
                state.set("room2.completed", true);
                saveState();
                for (org.bukkit.entity.Player player : world.getPlayers())
                    player.sendMessage("§a§lCATACOMBS COMPLETATE! §7La barriera verso Abyss Shrine si è aperta.");
            } catch (Exception ex) {
                getLogger().severe("Could not open Catacombs gate after wave: " + ex);
            }
        }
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
                state.set("room1.completed", true);
                saveState();
                for (org.bukkit.entity.Player player : world.getPlayers()) {
                    player.sendMessage("§a§lENTRANCE COMPLETATA! §7La barriera viola si è aperta.");
                }
            } catch (Exception ex) {
                getLogger().severe("Could not open Entrance gate after the wave: " + ex);
            }
        }
    }


    private void startRoom2(CommandSender sender) {
        World world = Bukkit.getWorld(GATE_WORLD);
        if (world == null) {
            sender.sendMessage("§c[AbyssGate] Mondo " + GATE_WORLD + " non caricato.");
            return;
        }
        if (!state.getBoolean("active")) {
            sender.sendMessage("§c[AbyssGate] Nessun dungeon attivo.");
            return;
        }
        String rank = state.getString("rank", "").toUpperCase(Locale.ROOT);
        int count;
        double health;
        double damage;
        double speed;
        switch (rank) {
            case "E" -> { count = 6; health = 22.0; damage = 4.0; speed = 0.27; }
            case "D" -> { count = 8; health = 25.0; damage = 4.5; speed = 0.28; }
            case "C" -> { count = 10; health = 28.0; damage = 5.0; speed = 0.29; }
            case "B" -> { count = 12; health = 31.0; damage = 5.5; speed = 0.30; }
            case "A" -> { count = 14; health = 34.0; damage = 6.0; speed = 0.31; }
            case "S" -> { count = 16; health = 38.0; damage = 6.5; speed = 0.32; }
            case "SS" -> { count = 18; health = 42.0; damage = 7.0; speed = 0.33; }
            case "SSS" -> { count = 20; health = 46.0; damage = 7.5; speed = 0.34; }
            default -> { sender.sendMessage("§c[AbyssGate] Rank non valido."); return; }
        }
        List<String> previous = state.getStringList("room2.active-mobs");
        if (state.getBoolean("room2.started") && !previous.isEmpty()) {
            sender.sendMessage("§c[AbyssGate] Catacombs già attiva. Mob rimasti: " + previous.size());
            return;
        }
        List<Location> locations = findRoom2SpawnLocations(world, count);
        if (locations.size() < count) {
            sender.sendMessage("§c[AbyssGate] Non trovo " + count + " punti sicuri nelle Catacombs. Nessuna modifica eseguita.");
            return;
        }
        try {
            setSecondGate(world, true);
            List<String> activeIds = new ArrayList<>();
            int archers = (count + 1) / 2;
            for (int i = 0; i < count; i++) {
                boolean archer = i < archers;
                if (archer) {
                    Skeleton mob = world.spawn(locations.get(i), Skeleton.class);
                    mob.setCustomName("§5§lShadow Archer");
                    mob.setCustomNameVisible(true);
                    mob.setPersistent(true);
                    mob.setRemoveWhenFarAway(false);
                    mob.setGlowing(true);
                    mob.getAttribute(Attribute.MAX_HEALTH).setBaseValue(health);
                    mob.setHealth(health);
                    mob.getAttribute(Attribute.MOVEMENT_SPEED).setBaseValue(speed);
                    EntityEquipment eq = mob.getEquipment();
                    if (eq != null) {
                        eq.setHelmet(new ItemStack(Material.CHAINMAIL_HELMET));
                        eq.setChestplate(new ItemStack(Material.CHAINMAIL_CHESTPLATE));
                        eq.setItemInMainHand(new ItemStack(Material.BOW));
                        eq.setHelmetDropChance(0f); eq.setChestplateDropChance(0f); eq.setItemInMainHandDropChance(0f);
                    }
                    mob.getPersistentDataContainer().set(room2MobKey, PersistentDataType.BYTE, (byte) 1);
                    activeIds.add(mob.getUniqueId().toString());
                } else {
                    Husk mob = world.spawn(locations.get(i), Husk.class);
                    mob.setCustomName("§8§lShadow Assassin");
                    mob.setCustomNameVisible(true);
                    mob.setPersistent(true);
                    mob.setRemoveWhenFarAway(false);
                    mob.setGlowing(true);
                    mob.getAttribute(Attribute.MAX_HEALTH).setBaseValue(health * 0.85);
                    mob.setHealth(health * 0.85);
                    mob.getAttribute(Attribute.ATTACK_DAMAGE).setBaseValue(damage);
                    mob.getAttribute(Attribute.MOVEMENT_SPEED).setBaseValue(speed + 0.08);
                    EntityEquipment eq = mob.getEquipment();
                    if (eq != null) {
                        eq.setHelmet(new ItemStack(Material.CHAINMAIL_HELMET));
                        eq.setChestplate(new ItemStack(Material.CHAINMAIL_CHESTPLATE));
                        eq.setItemInMainHand(new ItemStack(Material.IRON_SWORD));
                        eq.setHelmetDropChance(0f); eq.setChestplateDropChance(0f); eq.setItemInMainHandDropChance(0f);
                    }
                    mob.getPersistentDataContainer().set(room2MobKey, PersistentDataType.BYTE, (byte) 1);
                    activeIds.add(mob.getUniqueId().toString());
                }
            }
            state.set("room2.active-mobs", activeIds);
            state.set("room2.rank", rank);
            state.set("room2.started", true);
            saveState();
            sender.sendMessage("§5[AbyssGate] §dCatacombs avviate! §f" + archers + " Shadow Archers e " + (count - archers) + " Shadow Assassins §d(rank " + rank + ").");
            sender.sendMessage("§7La barriera viola si aprirà quando saranno sconfitti tutti.");
        } catch (Exception ex) {
            sender.sendMessage("§c[AbyssGate] Errore durante l'avvio Catacombs: " + ex.getMessage());
            getLogger().severe(ex.toString());
        }
    }

    private List<Location> findRoom2SpawnLocations(World world, int count) {
        List<Location> locations = new ArrayList<>();
        int centerX = 142;
        int centerZ = 220;
        for (int radius = 0; radius <= 15 && locations.size() < count; radius += 2) {
            for (int dx = -radius; dx <= radius && locations.size() < count; dx += 2) {
                for (int dz = -radius; dz <= radius && locations.size() < count; dz += 2) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius || dx * dx + dz * dz > 225) continue;
                    for (int y = 109; y <= 125; y++) {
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

    private void setSecondGate(World world, boolean close) {
        if (close) {
            for (int y = GATE2_MIN_Y; y <= GATE2_MAX_Y; y++) {
                for (int z = GATE2_MIN_Z; z <= GATE2_MAX_Z; z++) {
                    Material type = world.getBlockAt(GATE2_X, y, z).getType();
                    if (type != Material.AIR && type != Material.PURPLE_STAINED_GLASS) {
                        throw new IllegalStateException("Blocco non vuoto alla seconda barriera (" + GATE2_X + " " + y + " " + z + ": " + type + "). Non ho modificato nulla.");
                    }
                }
            }
            for (int y = GATE2_MIN_Y; y <= GATE2_MAX_Y; y++)
                for (int z = GATE2_MIN_Z; z <= GATE2_MAX_Z; z++)
                    world.getBlockAt(GATE2_X, y, z).setType(Material.PURPLE_STAINED_GLASS, false);
            state.set("second-gate-closed", true);
        } else {
            for (int y = GATE2_MIN_Y; y <= GATE2_MAX_Y; y++)
                for (int z = GATE2_MIN_Z; z <= GATE2_MAX_Z; z++)
                    if (world.getBlockAt(GATE2_X, y, z).getType() == Material.PURPLE_STAINED_GLASS)
                        world.getBlockAt(GATE2_X, y, z).setType(Material.AIR, false);
            state.set("second-gate-closed", false);
        }
        saveState();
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

    // Automatically maintains one randomly placed portal in the main world.
    private void checkAutoPortal() {
        if (state.getBoolean("active")) return;
        long nextAt = state.getLong("next-portal-at", 0L);
        if (nextAt == 0L) {
            nextAt = System.currentTimeMillis();
            state.set("next-portal-at", nextAt);
            saveState();
        }
        if (System.currentTimeMillis() < nextAt) return;

        World world = Bukkit.getWorld("world");
        if (world == null) {
            state.set("next-portal-at", System.currentTimeMillis() + 300_000L);
            saveState();
            getLogger().warning("Automatic portal delayed: world 'world' is not loaded.");
            return;
        }
        File schematicFile = new File(Bukkit.getWorldContainer(), "plugins/WorldEdit/schematics/SkullNPv12-63.schem");
        if (!schematicFile.isFile()) {
            state.set("next-portal-at", System.currentTimeMillis() + 300_000L);
            saveState();
            getLogger().warning("Automatic portal delayed: dungeon schematic not found.");
            return;
        }

        try {
            Clipboard clipboard = readSchematic(schematicFile);
            BlockVector3 dimensions = clipboard.getDimensions();
            int width = dimensions.getBlockX(), height = dimensions.getBlockY(), depth = dimensions.getBlockZ();
            Location spawn = world.getSpawnLocation();
            ThreadLocalRandom random = ThreadLocalRandom.current();

            for (int attempt = 0; attempt < 18; attempt++) {
                double angle = random.nextDouble(0.0, Math.PI * 2.0);
                int distance = random.nextInt(700, 1601);
                int x = spawn.getBlockX() + (int)Math.round(Math.cos(angle) * distance) - width / 2;
                int z = spawn.getBlockZ() + (int)Math.round(Math.sin(angle) * distance) - depth / 2;
                // Never synchronously generate/load chunks during the automatic search.
                int minChunkX = Math.floorDiv(x, 16);
                int maxChunkX = Math.floorDiv(x + width - 1, 16);
                int minChunkZ = Math.floorDiv(z, 16);
                int maxChunkZ = Math.floorDiv(z + depth - 1, 16);
                boolean chunksLoaded = true;
                for (int cx = minChunkX; cx <= maxChunkX && chunksLoaded; cx++) {
                    for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                        if (!world.isChunkLoaded(cx, cz)) { chunksLoaded = false; break; }
                    }
                }
                if (!chunksLoaded) continue;
                int y = world.getHighestBlockYAt(x + width / 2, z + depth / 2) - 1;

                if (y < world.getMinHeight() + 2 || y + height >= world.getMaxHeight() - 4) continue;
                Location center = new Location(world, x + width / 2.0, y, z + depth / 2.0);
                if (!world.getWorldBorder().isInside(center)) continue;

                boolean safe = true;
                for (int dx = 0; dx < width && safe; dx++) {
                    for (int dy = 0; dy < height && safe; dy++) {
                        for (int dz = 0; dz < depth; dz++) {
                            var block = world.getBlockAt(x + dx, y + dy, z + dz);
                            Material type = block.getType();
                            if (block.getState() instanceof org.bukkit.block.TileState
                                || (!type.isAir() && !isNaturalTerrain(type))) {
                                safe = false;
                                break;
                            }
                        }
                    }
                }
                if (!safe) continue;

                for (Entity entity : world.getNearbyEntities(
                    new org.bukkit.util.BoundingBox(x, y, z, x + width, y + height, z + depth))) {
                    if (entity instanceof org.bukkit.entity.Player) { safe = false; break; }
                }
                if (!safe) continue;

                String rank = randomPortalRank();
                paste(world, x, y, z, rank);
                getLogger().info("Automatic " + rank + "-rank portal opened in world at " + x + ", " + y + ", " + z);
                return;
            }
            state.set("next-portal-at", System.currentTimeMillis() + 300_000L);
            saveState();
            getLogger().warning("No safe natural location found for the automatic portal; retrying in 5 minutes.");
        } catch (Exception ex) {
            state.set("next-portal-at", System.currentTimeMillis() + 300_000L);
            saveState();
            getLogger().severe("Automatic portal creation failed; retrying in 5 minutes: " + ex.getMessage());
        }
    }

    private boolean isNaturalTerrain(Material type) {
        return type == Material.STONE || type == Material.DEEPSLATE || type == Material.DIRT
            || type == Material.GRASS_BLOCK || type == Material.COARSE_DIRT || type == Material.ROOTED_DIRT
            || type == Material.PODZOL || type == Material.MYCELIUM || type == Material.MUD
            || type == Material.CLAY || type == Material.GRAVEL || type == Material.SAND
            || type == Material.RED_SAND || type == Material.SANDSTONE || type == Material.RED_SANDSTONE
            || type == Material.GRANITE || type == Material.DIORITE || type == Material.ANDESITE
            || type == Material.TUFF || type == Material.CALCITE || type == Material.DRIPSTONE_BLOCK
            || type == Material.MOSS_BLOCK || type == Material.SNOW || type == Material.SNOW_BLOCK
            || type == Material.ICE || type == Material.PACKED_ICE || type == Material.BLUE_ICE
            || type == Material.OAK_LOG || type == Material.SPRUCE_LOG || type == Material.BIRCH_LOG
            || type == Material.JUNGLE_LOG || type == Material.ACACIA_LOG || type == Material.DARK_OAK_LOG
            || type == Material.MANGROVE_LOG || type == Material.CHERRY_LOG || type == Material.OAK_LEAVES
            || type == Material.SPRUCE_LEAVES || type == Material.BIRCH_LEAVES || type == Material.JUNGLE_LEAVES
            || type == Material.ACACIA_LEAVES || type == Material.DARK_OAK_LEAVES
            || type == Material.MANGROVE_LEAVES || type == Material.CHERRY_LEAVES
            || type == Material.AIR || type == Material.CAVE_AIR || type == Material.VOID_AIR;
    }

    private String randomPortalRank() {
        int roll = ThreadLocalRandom.current().nextInt(100);
        if (roll < 30) return "E";
        if (roll < 54) return "D";
        if (roll < 72) return "C";
        if (roll < 84) return "B";
        if (roll < 92) return "A";
        if (roll < 97) return "S";
        if (roll < 99) return "SS";
        return "SSS";
    }

    private void paste(World world, int x, int y, int z, String rank) throws Exception {
        if (state.getBoolean("active")) throw new IllegalStateException("Esiste già una dungeon attiva. Chiudila prima di crearne un'altra.");
        File schematicFile = new File(Bukkit.getWorldContainer(), "plugins/WorldEdit/schematics/SkullNPv12-63.schem");
        if (!schematicFile.isFile()) throw new IllegalStateException("Schematic non trovato: " + schematicFile.getPath());
        backupFile = new File(dataDir, "dungeon-backup-" + world.getName().replaceAll("[^A-Za-z0-9._-]", "_") + "-" + x + "-" + y + "-" + z + ".schem");
        if (backupFile.exists()) throw new IllegalStateException("Esiste già un backup per queste coordinate. Usa un'altra posizione o ripristina prima.");
        {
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
        try (EditSession edit = WorldEdit.getInstance().newEditSessionBuilder()
                .world(BukkitAdapter.adapt(world))
                .fastMode(true)
                .build()) {
            Operations.complete(new ClipboardHolder(schematic).createPaste(edit).to(BlockVector3.at(x, y, z)).ignoreAirBlocks(false).build());
        }
        placeColoredCore(world, x, y, z, rank);
        resetDungeonProgress();
        state.set("active", true); state.set("boss-defeated", false); state.set("boss.completed", false);
        state.set("backup-file", backupFile.getName());
        state.set("world", world.getName()); state.set("x", x); state.set("y", y); state.set("z", z);
        state.set("rank", rank); state.set("created-at", System.currentTimeMillis());
        state.set("expires-at", System.currentTimeMillis() + DUNGEON_DURATION_MILLIS);
        state.set("next-portal-at", System.currentTimeMillis() + DUNGEON_DURATION_MILLIS);
        saveState();
    }

    private void restore() throws Exception {
        String savedBackup = state.getString("backup-file");
        File restoreFile = (savedBackup == null || savedBackup.isBlank())
            ? new File(dataDir, "dungeon-backup.schem") : new File(dataDir, savedBackup);
        if (!restoreFile.isFile()) throw new IllegalStateException("Backup non trovato: " + restoreFile.getName());
        String worldName = state.getString("world");
        World world = Bukkit.getWorld(worldName);
        if (world == null) throw new IllegalStateException("Mondo salvato non caricato: " + worldName);
        Clipboard backup = readSchematic(restoreFile);
        try (EditSession edit = WorldEdit.getInstance().newEditSession(BukkitAdapter.adapt(world))) {
            Operations.complete(new ClipboardHolder(backup).createPaste(edit).to(backup.getOrigin()).ignoreAirBlocks(false).build());
        }
        restoreFile.delete();
        state.set("backup-file", null);
        resetDungeonProgress();
        state.set("active", false); state.set("boss-defeated", false); state.set("expires-at", 0L);
        state.set("world", null);
        state.set("next-portal-at", System.currentTimeMillis());
        saveState();
    }


    // Starts each chamber automatically when a player enters it, in sequence.
    @EventHandler
    public void onDungeonRoomEnter(PlayerMoveEvent event) {
        if (event.getTo() == null) return;
        Location from = event.getFrom();
        Location to = event.getTo();
        if (from.getBlockX() == to.getBlockX() && from.getBlockY() == to.getBlockY()
            && from.getBlockZ() == to.getBlockZ()) return;

        // The colored stained-glass aperture is the entrance trigger in the portal structure.
        if (state.getBoolean("active") && isInsidePortalAperture(to) && !isInsidePortalAperture(from)) {
            World dungeon = Bukkit.getWorld(GATE_WORLD);
            if (dungeon == null) {
                event.getPlayer().sendMessage("§c[AbyssGate] Il mondo DungeonWorld non è caricato.");
                return;
            }
            Location entrance = new Location(dungeon, 142.5, 110.0, 291.5, 180.0f, 0.0f);
            event.getPlayer().sendMessage("§5§lPORTALE ABISSALE §7- Dungeon rank §d" + state.getString("rank", "E"));
            event.getPlayer().teleport(entrance);
            return;
        }

        if (!to.getWorld().getName().equals(GATE_WORLD) || !state.getBoolean("active")) return;

        if (inside(to, 142, 291, 20) && !state.getBoolean("room1.completed")
            && !state.getBoolean("room1.started")) {
            startRoom1(event.getPlayer());
        } else if (inside(to, 142, 220, 23) && state.getBoolean("room1.completed")
            && !state.getBoolean("room2.completed") && !state.getBoolean("room2.started")) {
            startRoom2(event.getPlayer());
        } else if (inside(to, 73, 221, 25) && state.getBoolean("room2.completed")
            && !state.getBoolean("room3.completed") && !state.getBoolean("room3.started")) {
            startWaveRoom(event.getPlayer(), 3);
        } else if (inside(to, 73, 146, 27) && state.getBoolean("room3.completed")
            && !state.getBoolean("room4.completed") && !state.getBoolean("room4.started")) {
            startWaveRoom(event.getPlayer(), 4);
        } else if (inside(to, 168, 145, 45) && state.getBoolean("room4.completed")
            && !state.getBoolean("boss-defeated") && !state.getBoolean("boss.started")) {
            startMonarch(event.getPlayer());
        }
    }

    private boolean isInsidePortalAperture(Location loc) {
        String portalWorld = state.getString("world", "");
        if (loc.getWorld() == null || !loc.getWorld().getName().equals(portalWorld)) return false;
        int x = state.getInt("x");
        int y = state.getInt("y");
        int z = state.getInt("z");
        return loc.getBlockX() >= x + 30 && loc.getBlockX() <= x + 42
            && loc.getBlockY() >= y + 4 && loc.getBlockY() <= y + 24
            && Math.abs(loc.getZ() - (z + 30.5)) <= 1.35;
    }

    private boolean inside(Location loc, int centerX, int centerZ, int radius) {
        double dx = loc.getX() - (centerX + 0.5);
        double dz = loc.getZ() - (centerZ + 0.5);
        return dx * dx + dz * dz <= (double) radius * radius;
    }

    private void resetDungeonProgress() {
        for (int room = 1; room <= 4; room++) {
            String key = "room" + room;
            state.set(key + ".started", false);
            state.set(key + ".completed", false);
            state.set(key + ".active-mobs", new ArrayList<String>());
        }
        state.set("boss.started", false);
        state.set("boss.completed", false);
        state.set("boss.uuid", null);
        state.set("boss.army-count", 0);
        monarchId = null;
        if (monarchBar != null) { monarchBar.removeAll(); monarchBar = null; }
    }

    // Chunks may be unloaded when the 4-hour timer expires. Remove stale dungeon
    // mobs as soon as those chunks are loaded again.
    @EventHandler
    public void onDungeonChunkLoad(ChunkLoadEvent event) {
        long expiresAt = state.getLong("expires-at", 0L);
        boolean expired = expiresAt > 0L && System.currentTimeMillis() >= expiresAt;
        if (state.getBoolean("active") && !expired) return;
        for (Entity entity : event.getChunk().getEntities()) {
            var pdc = entity.getPersistentDataContainer();
            if (pdc.has(shadowWarriorKey, PersistentDataType.BYTE)
                || pdc.has(room2MobKey, PersistentDataType.BYTE)
                || pdc.has(room3MobKey, PersistentDataType.BYTE)
                || pdc.has(room4MobKey, PersistentDataType.BYTE)
                || pdc.has(monarchKey, PersistentDataType.BYTE)) {
                entity.remove();
            }
        }
    }

    // Runs on startup and every minute. System.currentTimeMillis() means the timer
    // continues while the Minecraft server is offline.
    private void checkDungeonExpiry() {
        if (!state.getBoolean("active")) return;
        long expiresAt = state.getLong("expires-at", 0L);
        if (expiresAt <= 0L) {
            // Legacy active portals receive a one-time four-hour deadline.
            expiresAt = System.currentTimeMillis() + DUNGEON_DURATION_MILLIS;
            state.set("expires-at", expiresAt);
            saveState();
            getLogger().warning("Legacy active dungeon had no expiry timestamp; starting a 4-hour timer now.");
            return;
        }
        if (System.currentTimeMillis() < expiresAt) return;

        World dungeonWorld = Bukkit.getWorld(GATE_WORLD);
        if (dungeonWorld != null) {
            for (Entity entity : dungeonWorld.getEntities()) {
                var pdc = entity.getPersistentDataContainer();
                if (pdc.has(shadowWarriorKey, PersistentDataType.BYTE)
                    || pdc.has(room2MobKey, PersistentDataType.BYTE)
                    || pdc.has(room3MobKey, PersistentDataType.BYTE)
                    || pdc.has(room4MobKey, PersistentDataType.BYTE)
                    || pdc.has(monarchKey, PersistentDataType.BYTE)) {
                    entity.remove();
                }
            }
        }
        try {
            restore();
            getLogger().info("Dungeon expired after its 4-hour real-time timer. Portal area restored and dungeon mobs cleared.");
            if (dungeonWorld != null) for (org.bukkit.entity.Player player : dungeonWorld.getPlayers())
                player.sendMessage("§5§lIL PORTALE SI È CHIUSO §7La dungeon è scaduta.");
        } catch (Exception ex) {
            getLogger().severe("Dungeon timer expired, but cleanup failed: " + ex.getMessage());
        }
    }

    private void saveState() { try { state.save(stateFile); } catch (Exception e) { getLogger().severe("Could not save state: " + e.getMessage()); } }
}
