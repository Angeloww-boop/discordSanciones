package com.tuservidor.discordsanciones.discord;

import com.tuservidor.discordsanciones.DiscordSanctionsPlugin;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.JDABuilder;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.CommandData;
import net.dv8tion.jda.api.interactions.commands.build.Commands;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.api.interactions.commands.build.SlashCommandData;
import net.dv8tion.jda.api.requests.GatewayIntent;
import java.util.List;

public class DiscordBot {
   private final DiscordSanctionsPlugin plugin;
   private JDA jda;
   private EmbedFactory embedFactory;
   private TemplateRepository templateRepository;
   private HistoryService historyService;
   private SanctionListener listener;

   public DiscordBot(DiscordSanctionsPlugin plugin) {
      this.plugin = plugin;
   }

   public boolean start() {
      String token = this.plugin.getConfig().getString("discord.token", "");
      if (!token.isEmpty() && !token.equals("TU_TOKEN_AQUI")) {
         this.embedFactory = new EmbedFactory(this.plugin);
         this.templateRepository = new TemplateRepository(this.plugin);
         this.templateRepository.refrescarSiCambio();
         this.historyService = new HistoryService(this.plugin);
         this.listener = new SanctionListener(this.plugin, this.embedFactory, this.templateRepository, this.historyService);

         try {
            this.jda = JDABuilder.createDefault(token, GatewayIntent.GUILD_MESSAGES).addEventListeners(this.listener).build();
            this.jda.awaitReady();
         } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            this.plugin.getLogger().severe("Error al conectar el bot de Discord: " + e.getMessage());
            return false;
         } catch (RuntimeException e) {
            this.plugin.getLogger().severe("Error al conectar el bot de Discord (¿token inválido?): " + e.getMessage());
            return false;
         }

         this.registerSlashCommands();
         return true;
      } else {
         this.plugin.getLogger().severe("Debes configurar discord.token en config.yml");
         return false;
      }
   }

   private void registerSlashCommands() {
      String guildId = this.plugin.getConfig().getString("discord.guild-id", "");
      Guild guild = this.jda.getGuildById(guildId);
      if (guild == null) {
         this.plugin.getLogger().severe("No se encontró el servidor de Discord con guild-id: " + guildId);
      } else {
         List<CommandData> commands = List.of(
            this.comandoSancion("ban", "Banea a un jugador con un template o con una sanción personalizada")
               .addOption(OptionType.BOOLEAN, "ip", "Si es true banea también la IP (banip); si no, solo la cuenta. Por defecto: config", false),
            Commands.slash("unban", "Desbanea a un jugador")
               .addOption(OptionType.STRING, "jugador", "Nombre del jugador", true)
               .addOptions(new OptionData(OptionType.STRING, "razon", "Razón para quitar la sanción", false).setAutoComplete(true))
               .addOption(OptionType.BOOLEAN, "silencioso", "Si es true, no se anuncia en el juego (equivale a -s)", false),
            this.comandoSancion("mute", "Mutea a un jugador con un template o con una sanción personalizada"),
            Commands.slash("unmute", "Desmutea a un jugador")
               .addOption(OptionType.STRING, "jugador", "Nombre del jugador", true)
               .addOptions(new OptionData(OptionType.STRING, "razon", "Razón para quitar la sanción", false).setAutoComplete(true))
               .addOption(OptionType.BOOLEAN, "silencioso", "Si es true, no se anuncia en el juego (equivale a -s)", false),
            Commands.slash("checkban", "Muestra el ban activo de un jugador (si tiene)")
               .addOption(OptionType.STRING, "jugador", "Nombre del jugador", true)
               .addOption(OptionType.BOOLEAN, "publico", "Si es true, la respuesta se ve en el canal (por defecto solo tú)", false),
            Commands.slash("checkmute", "Muestra el mute activo de un jugador (si tiene)")
               .addOption(OptionType.STRING, "jugador", "Nombre del jugador", true)
               .addOption(OptionType.BOOLEAN, "publico", "Si es true, la respuesta se ve en el canal (por defecto solo tú)", false),
            Commands.slash("history", "Muestra el historial de sanciones de un jugador")
               .addOption(OptionType.STRING, "jugador", "Nombre del jugador", true)
               .addOption(OptionType.BOOLEAN, "publico", "Si es true, la respuesta se ve en el canal (por defecto solo tú)", false),
            Commands.slash("testembed", "Muestra una vista previa del embed configurado en config.yml")
               .addOptions(
                  new OptionData(OptionType.STRING, "tipo", "Tipo de sanción a previsualizar (por defecto: ban)", false)
                     .addChoice("Ban", "ban")
                     .addChoice("Mute", "mute")
                     .addChoice("Unban", "unban")
                     .addChoice("Unmute", "unmute")
               )
         );
         guild.updateCommands()
            .addCommands(commands)
            .queue(
               success -> this.plugin.getLogger().info("Comandos de Discord registrados correctamente."),
               error -> this.plugin.getLogger().severe("Error registrando comandos: " + error.getMessage())
            );
      }
   }

   /** Opciones comunes de /ban y /mute: el staff elige entre template o sanción personalizada. */
   private SlashCommandData comandoSancion(String nombre, String descripcion) {
      return Commands.slash(nombre, descripcion)
         .addOption(OptionType.STRING, "jugador", "Nombre del jugador", true)
         .addOptions(
            new OptionData(OptionType.STRING, "modo", "Usar un template de LiteBans o una sanción personalizada", true)
               .addChoice("📋 Template", SanctionListener.MODO_TEMPLATE)
               .addChoice("✏️ Personalizada", SanctionListener.MODO_PERSONALIZADA),
            new OptionData(OptionType.STRING, "razon", "Template de LiteBans, o razón libre si es personalizada", true).setAutoComplete(true)
         )
         .addOption(OptionType.STRING, "duracion", "Solo personalizada. Ej: 1d, 12h, 30m (vacío = permanente)", false)
         .addOption(OptionType.BOOLEAN, "permanente", "Solo personalizada. Si es true, ignora la duración", false)
         .addOption(OptionType.BOOLEAN, "silencioso", "Si es true, no se anuncia en el juego (equivale a -s)", false);
   }

   public void reloadRuntimeConfig() {
      if (this.listener != null) {
         this.listener.onConfigReload();
      }
   }

   public void shutdown() {
      if (this.jda != null) {
         this.jda.shutdown();
      }
   }
}
