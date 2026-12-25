package com.tuservidor.discordsanciones;

import com.tuservidor.discordsanciones.discord.DiscordBot;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

public class DiscordSanctionsPlugin extends JavaPlugin {
   private static DiscordSanctionsPlugin instance;
   private DiscordBot discordBot;

   public void onEnable() {
      instance = this;
      this.saveDefaultConfig();
      this.discordBot = new DiscordBot(this);
      boolean started = this.discordBot.start();
      if (!started) {
         this.getLogger().severe("No se pudo iniciar el bot de Discord. Revisa el token en config.yml.");
      }
   }

   public void onDisable() {
      if (this.discordBot != null) {
         this.discordBot.shutdown();
      }
   }

   public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
      if (command.getName().equalsIgnoreCase("sanciones")) {
         if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
            this.reloadConfig();
            if (this.discordBot != null) {
               this.discordBot.reloadRuntimeConfig();
            }

            sender.sendMessage("§aConfiguración de DiscordSanciones recargada.");
            return true;
         } else {
            sender.sendMessage("§eUso: /sanciones reload");
            return true;
         }
      } else {
         return false;
      }
   }

   public static DiscordSanctionsPlugin getInstance() {
      return instance;
   }
}
