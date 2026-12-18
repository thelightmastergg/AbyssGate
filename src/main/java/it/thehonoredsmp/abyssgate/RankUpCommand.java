package it.thehonoredsmp.abyssgate;

import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.model.user.User;
import net.luckperms.api.node.types.InheritanceNode;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.NamespacedKey;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class RankUpCommand implements CommandExecutor {
    private record Step(String previous, String target, String relicRank, double price) {}

    private final AbyssGate plugin;
    private final NamespacedKey relicKey;
    private final Map<String, Step> steps = new HashMap<>();
    private final java.util.Set<UUID> processing = ConcurrentHashMap.newKeySet();
    private final File honoredFile;
    private final YamlConfiguration honoredData;

    public RankUpCommand(AbyssGate plugin, NamespacedKey relicKey) {
        this.plugin = plugin;
        this.relicKey = relicKey;
        this.honoredFile = new File(plugin.getDataFolder(), "honored-owner.yml");
        this.honoredData = YamlConfiguration.loadConfiguration(honoredFile);
        add("monster", "dog", "E", 50000);
        add("vip", "monster", "D", 100000);
        add("mvp", "vip", "C", 250000);
        add("lord", "mvp", "B", 500000);
        add("heavenly", "lord", "A", 1000000);
        add("demon", "heavenly", "SS", 2000000);
        add("thehonoredone", "demon", "SSS", 5000000);
    }

    private void add(String target, String previous, String relicRank, double price) {
        steps.put(target, new Step(previous, target, relicRank, price));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof ConsoleCommandSender)) {
            sender.sendMessage("§cQuesto comando può essere eseguito solo dal menu dei rank.");
            return true;
        }
        if (args.length != 2) {
            sender.sendMessage("Uso: rankup <giocatore_online> <rank>");
            return true;
        }
        Player player = Bukkit.getPlayerExact(args[0]);
        Step step = steps.get(args[1].toLowerCase(java.util.Locale.ROOT));
        if (player == null || step == null) {
            sender.sendMessage("§cGiocatore non online o rank non valido.");
            return true;
        }
        if (!processing.add(player.getUniqueId())) {
            player.sendMessage("§cPromozione già in elaborazione, attendi.");
            return true;
        }
        try {
            promote(player, step);
        } catch (Exception ex) {
            plugin.getLogger().severe("Rank-up error for " + player.getName() + ": " + ex);
            player.sendMessage("§cErrore durante la promozione. Contatta lo staff.");
            processing.remove(player.getUniqueId());
        }
        return true;
    }

    private void promote(Player player, Step step) {
        RegisteredServiceProvider<Economy> registration =
            Bukkit.getServicesManager().getRegistration(Economy.class);
        if (registration == null) {
            player.sendMessage("§cEconomia Vault non disponibile. Avvisa lo staff.");
            processing.remove(player.getUniqueId());
            return;
        }
        Economy economy = registration.getProvider();
        LuckPerms luckPerms;
        try {
            luckPerms = LuckPermsProvider.get();
        } catch (IllegalStateException ex) {
            player.sendMessage("§cLuckPerms non disponibile. Avvisa lo staff.");
            processing.remove(player.getUniqueId());
            return;
        }

        User user = luckPerms.getUserManager().getUser(player.getUniqueId());
        if (user == null) {
            player.sendMessage("§cProfilo LuckPerms non caricato. Riprova.");
            processing.remove(player.getUniqueId());
            return;
        }
        String current = user.getPrimaryGroup().toLowerCase(java.util.Locale.ROOT);
        boolean validPrevious = current.equals(step.previous())
            || (step.target().equals("monster") && current.equals("default"));
        if (!validPrevious) {
            int currentLevel = rankLevel(current);
            int requiredLevel = rankLevel(step.previous());
            if (currentLevel > requiredLevel) {
                rankMessage(player, "§cPromozione non disponibile", "§7Hai già un rank superiore a §e" + rankDisplay(step.target()) + "§7.", "§7Rank attuale: §f" + rankDisplay(current) + "§7.");
            } else {
                rankMessage(player, "§cRequisito di rank mancante", "§7Per ottenere §e" + rankDisplay(step.target()) + "§7 devi essere §f" + rankDisplay(step.previous()) + "§7.", "§7Rank attuale: §f" + rankDisplay(current) + "§7.");
            }
            processing.remove(player.getUniqueId());
            return;
        }
        if (luckPerms.getGroupManager().getGroup(step.target()) == null) {
            player.sendMessage("§cIl gruppo LuckPerms " + step.target() + " non esiste. Avvisa lo staff.");
            processing.remove(player.getUniqueId());
            return;
        }
        if (step.target().equals("thehonoredone")) {
            String owner = honoredData.getString("owner-uuid", "");
            if (!owner.isEmpty() && !owner.equals(player.getUniqueId().toString())) {
                player.sendMessage("§cThe Honored One è già stato conquistato da un altro giocatore.");
                processing.remove(player.getUniqueId());
                return;
            }
        }

        int relicSlot = findRelic(player, step.relicRank());
        if (relicSlot < 0) {
            rankMessage(player, "§cReliquia mancante", "§7Ti serve: §e" + relicName(step.relicRank()) + " §8(§f" + step.relicRank() + "§8)", "§7Controlla l'inventario e riprova.");
            processing.remove(player.getUniqueId());
            return;
        }
        if (!economy.has(player, step.price())) {
            rankMessage(player, "§cSaldo insufficiente", "§7Prezzo richiesto: §6$" + String.format(java.util.Locale.US, "%,.0f", step.price()), "§7Accumula denaro e riprova.");
            processing.remove(player.getUniqueId());
            return;
        }

        var withdrawal = economy.withdrawPlayer(player, step.price());
        if (!withdrawal.transactionSuccess()) {
            player.sendMessage("§cPagamento non riuscito. Non è stato consumato nulla.");
            processing.remove(player.getUniqueId());
            return;
        }

        ItemStack relic = player.getInventory().getItem(relicSlot);
        ItemStack backup = relic.clone();
        if (relic.getAmount() > 1) relic.setAmount(relic.getAmount() - 1);
        else player.getInventory().setItem(relicSlot, null);

        user.data().remove(InheritanceNode.builder(step.previous()).build());
        user.data().add(InheritanceNode.builder(step.target()).build());
        user.setPrimaryGroup(step.target());

        luckPerms.getUserManager().saveUser(user).whenComplete((saved, error) ->
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (error != null) {
                    economy.depositPlayer(player, step.price());
                    player.getInventory().addItem(backup).values().forEach(leftover ->
                        player.getWorld().dropItemNaturally(player.getLocation(), leftover));
                    player.sendMessage("§cSalvataggio LuckPerms non riuscito: pagamento e reliquia restituiti.");
                    plugin.getLogger().severe("Could not save LuckPerms rank for " + player.getName() + ": " + error);
                } else {
                    if (step.target().equals("thehonoredone")) {
                        honoredData.set("owner-uuid", player.getUniqueId().toString());
                        try { honoredData.save(honoredFile); }
                        catch (IOException ex) { plugin.getLogger().severe("Could not save Honored One owner: " + ex); }
                    }
                    player.sendTitle("§6§lRANK UP!", "§eNuovo rank: §f" + rankDisplay(step.target()), 10, 80, 20);
                    rankMessage(player, "§aPromozione completata!", "§7Nuovo rank: §e" + rankDisplay(step.target()) + "§7.", "§7Reliquia: §f" + relicName(step.relicRank()) + " §8• §7Costo: §6$" + String.format(java.util.Locale.US, "%,.0f", step.price()));
                    player.closeInventory();
                }
                processing.remove(player.getUniqueId());
            })
        );
    }

    private void rankMessage(Player player, String title, String line1, String line2) {
        player.sendMessage("§8§m--------------------------------");
        player.sendMessage("§6§l✦ RANK PROGRESSION");
        player.sendMessage(title);
        player.sendMessage(line1);
        player.sendMessage(line2);
        player.sendMessage("§8§m--------------------------------");
    }

    private int rankLevel(String rank) {
        return switch (rank.toLowerCase(java.util.Locale.ROOT)) {
            case "default", "dog" -> 0;
            case "monster" -> 1;
            case "vip" -> 2;
            case "mvp" -> 3;
            case "lord" -> 4;
            case "heavenly" -> 5;
            case "demon" -> 6;
            case "thehonoredone" -> 7;
            default -> -1;
        };
    }

    private String rankDisplay(String rank) {
        return switch (rank.toLowerCase(java.util.Locale.ROOT)) {
            case "default", "dog" -> "Dog";
            case "monster" -> "Monster";
            case "vip" -> "VIP";
            case "mvp" -> "MVP";
            case "lord" -> "Lord";
            case "heavenly" -> "Heavenly";
            case "demon" -> "Demon";
            case "thehonoredone" -> "The Honored One";
            default -> rank;
        };
    }

    private int findRelic(Player player, String rank) {
        for (int slot = 0; slot < player.getInventory().getSize(); slot++) {
            ItemStack item = player.getInventory().getItem(slot);
            if (item == null || !item.hasItemMeta()) continue;
            ItemMeta meta = item.getItemMeta();
            if (meta.getPersistentDataContainer().has(relicKey, PersistentDataType.STRING)
                && rank.equals(meta.getPersistentDataContainer().get(relicKey, PersistentDataType.STRING))) return slot;
        }
        return -1;
    }

    private String relicName(String rank) {
        return switch (rank) {
            case "E" -> "Pietra dell'Ombra";
            case "D" -> "Sigillo Maledetto";
            case "C" -> "Anima Cristallizzata";
            case "B" -> "Occhio Dimensionale";
            case "A" -> "Corona del Sovrano";
            case "S" -> "Reliquia del Trono";
            case "SS" -> "Cuore dell'Abisso";
            case "SSS" -> "Cuore del Monarca delle Ombre";
            default -> "Reliquia sconosciuta";
        };
    }
}
