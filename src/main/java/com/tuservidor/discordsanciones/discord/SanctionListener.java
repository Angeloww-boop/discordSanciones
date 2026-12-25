package com.tuservidor.discordsanciones.discord;

import com.tuservidor.discordsanciones.DiscordSanctionsPlugin;
import net.dv8tion.jda.api.entities.ISnowflake;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.events.interaction.command.CommandAutoCompleteInteractionEvent;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.interactions.commands.Command.Choice;
import net.dv8tion.jda.api.interactions.components.ActionRow;
import net.dv8tion.jda.api.interactions.components.buttons.Button;
import net.dv8tion.jda.api.requests.restaction.WebhookMessageCreateAction;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import litebans.api.Database;
import litebans.api.Entry;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;

public class SanctionListener extends ListenerAdapter {
   static final String MODO_TEMPLATE = "template";
   static final String MODO_PERSONALIZADA = "personalizada";
   private static final int HISTORY_MAX = 100;
   private final DiscordSanctionsPlugin plugin;
   private final EmbedFactory embedFactory;
   private final TemplateRepository templateRepository;
   private final HistoryService historyService;
   private static final Set<String> TIPOS_CON_DURACION_CONSULTABLE = Set.of("ban", "mute");

   public SanctionListener(DiscordSanctionsPlugin plugin, EmbedFactory embedFactory, TemplateRepository templateRepository, HistoryService historyService) {
      this.plugin = plugin;
      this.embedFactory = embedFactory;
      this.templateRepository = templateRepository;
      this.historyService = historyService;
   }

   @Override
   public void onCommandAutoCompleteInteraction(CommandAutoCompleteInteractionEvent event) {
      try {
         if (!event.getFocusedOption().getName().equals("razon")) {
            event.replyChoices(List.of()).queue();
            return;
         }

         OptionMapping modo = event.getOption("modo");
         if (modo != null && modo.getAsString().equals(MODO_PERSONALIZADA)) {
            event.replyChoices(List.of()).queue();
            return;
         }

         String commandName = event.getName().toLowerCase(Locale.ROOT);
         String escrito = event.getFocusedOption().getValue().toLowerCase(Locale.ROOT);
         List<String> razones = this.templateRepository.templatesPara(commandName);
         if (razones.isEmpty()) {
            razones = this.plugin.getConfig().getStringList("razones." + commandName);
         }

         List<Choice> opciones = razones.stream().filter(r -> r.toLowerCase(Locale.ROOT).contains(escrito)).limit(25L).map(r -> new Choice(r, r)).toList();
         event.replyChoices(opciones).queue();
      } catch (Exception e) {
         this.plugin.getLogger().log(Level.SEVERE, "Error en el autocompletado de razones para /" + event.getName(), e);
         event.replyChoices(List.of()).queue();
      }
   }

   public void onConfigReload() {
      this.templateRepository.refrescarSiCambio();
   }

   @Override
   public void onSlashCommandInteraction(SlashCommandInteractionEvent event) {
      try {
         this.handleSlashCommand(event);
      } catch (Exception e) {
         this.plugin.getLogger().log(Level.SEVERE, "Error procesando el comando /" + event.getName() + " de Discord", e);
         if (!event.isAcknowledged()) {
            event.reply("❌ Ocurrió un error interno. Revisa la consola del servidor.").setEphemeral(true).queue();
         }
      }
   }

   private void handleSlashCommand(SlashCommandInteractionEvent event) {
      String commandName = event.getName().toLowerCase(Locale.ROOT);
      if (commandName.equals("testembed")) {
         this.handleTestEmbed(event);
      } else if (commandName.equals("history")) {
         this.handleHistory(event);
      } else if (commandName.equals("checkban")) {
         this.handleCheck(event, false);
      } else if (commandName.equals("checkmute")) {
         this.handleCheck(event, true);
      } else {
         List<String> comandosValidos = List.of("ban", "unban", "mute", "unmute");
         if (comandosValidos.contains(commandName)) {
            String allowedChannelId = this.plugin.getConfig().getString("discord.command-channel-id", "");
            if (!event.getChannel().getId().equals(allowedChannelId)) {
               event.reply(this.msg("canal-incorrecto", "❌ Este comando solo puede usarse en el canal designado.")).setEphemeral(true).queue();
            } else {
               Member member = event.getMember();
               if (member != null && this.tienePermiso(member, commandName)) {
                  String jugador = this.opt(event, "jugador");
                  String razon = this.opt(event, "razon");
                  String duracion = this.opt(event, "duracion");
                  boolean silencioso = event.getOption("silencioso") != null && event.getOption("silencioso").getAsBoolean();
                  boolean permanente = event.getOption("permanente") != null && event.getOption("permanente").getAsBoolean();
                  Boolean usarIp = event.getOption("ip") != null ? event.getOption("ip").getAsBoolean() : null;
                  boolean esSancion = TIPOS_CON_DURACION_CONSULTABLE.contains(commandName);
                  boolean personalizada = MODO_PERSONALIZADA.equals(this.opt(event, "modo"));
                  if (esSancion && !personalizada) {
                     String error = this.validarTemplate(commandName, razon, duracion, permanente);
                     if (error != null) {
                        event.reply(error).setEphemeral(true).queue();
                        return;
                     }
                  }

                  SanctionData datos = this.datosIniciales(commandName, jugador, duracion, razon, permanente, personalizada, member);
                  String consoleCommand = this.buildConsoleCommand(commandName, jugador, duracion, razon, silencioso, permanente, usarIp);
                  if (consoleCommand == null) {
                     event.reply("❌ No se pudo construir el comando (faltan datos).").setEphemeral(true).queue();
                  } else {
                     this.plugin.getLogger().info("[DiscordSanciones] Ejecutando en consola: /" + consoleCommand);
                     event.deferReply(true).queue();
                     Bukkit.getScheduler().runTask(this.plugin, () -> {
                        try {
                           Bukkit.dispatchCommand(Bukkit.getConsoleSender(), consoleCommand);
                           event.getHook().sendMessage(this.msg("exito", "✅ Sanción aplicada correctamente.")).queue();
                           String logChannelId = this.plugin.getConfig().getString("discord.log-channel-id", "");
                           if (logChannelId != null && !logChannelId.isEmpty()) {
                              TextChannel logChannel = event.getJDA().getTextChannelById(logChannelId);
                              if (logChannel != null) {
                                 this.enviarEmbedDeLog(logChannel, datos);
                              }
                           }
                        } catch (Exception e) {
                           this.plugin.getLogger().log(Level.SEVERE, "Error ejecutando la sanción /" + commandName + " desde Discord", e);
                           event.getHook().sendMessage("❌ Ocurrió un error al ejecutar la sanción. Revisa la consola del servidor.").queue();
                        }
                     });
                  }
               } else {
                  event.reply(this.msg("sin-permiso", "❌ No tienes permiso para usar este comando.")).setEphemeral(true).queue();
               }
            }
         }
      }
   }

   /** En modo template la duración la decide LiteBans. Devuelve el mensaje de error, o null si es válido. */
   private String validarTemplate(String commandName, String razon, String duracion, boolean permanente) {
      if (permanente || duracion != null && !duracion.isEmpty()) {
         return this.msg(
            "template-con-duracion", "❌ Los templates ya definen su duración. Para elegirla tú, usa el modo **Personalizada**."
         );
      }

      // Si no se pudo leer templates.yml no hay contra qué validar: decide LiteBans.
      List<String> templates = this.templateRepository.templatesPara(commandName);
      if (!templates.isEmpty() && templates.stream().noneMatch(t -> t.equalsIgnoreCase(razon))) {
         return this.msg(
            "template-inexistente", "❌ Ese template no existe. Elige uno de la lista o usa el modo **Personalizada** para una razón libre."
         );
      }

      return null;
   }

   /** Datos conocidos al ejecutar el comando; los de ban/mute se completan luego consultando a LiteBans. */
   private SanctionData datosIniciales(
      String commandName, String jugador, String duracion, String razon, boolean permanente, boolean personalizada, Member member
   ) {
      String duracionInicial = "";
      String modo = "";
      if (TIPOS_CON_DURACION_CONSULTABLE.contains(commandName)) {
         modo = personalizada ? "Personalizada" : "Template";
         if (!personalizada) {
            duracionInicial = "Según el template";
         } else {
            duracionInicial = permanente || duracion == null || duracion.isEmpty() ? "Permanente" : duracion;
         }
      }

      return new SanctionData(
         commandName, jugador, duracionInicial, "", razon, modo, member.getUser().getName(), member.getAsMention()
      );
   }

   private LinkedHashSet<UUID> candidatosUuid(String jugador) {
      LinkedHashSet<UUID> set = new LinkedHashSet<>();
      set.add(UUID.nameUUIDFromBytes(("OfflinePlayer:" + jugador).getBytes(StandardCharsets.UTF_8)));

      try {
         set.add(Bukkit.getOfflinePlayer(jugador).getUniqueId());
      } catch (Exception e) {
      }

      return set;
   }

   private LinkedHashSet<UUID> todosLosUuid(String jugador) {
      LinkedHashSet<UUID> set = this.candidatosUuid(jugador);
      set.addAll(this.historyService.resolverUuidsPorNombre(jugador));
      return set;
   }

   private void enviarEmbedDeLog(TextChannel logChannel, SanctionData datos) {
      if (!TIPOS_CON_DURACION_CONSULTABLE.contains(datos.tipo())) {
         logChannel.sendMessageEmbeds(this.embedFactory.buildSanctionEmbed(datos)).queue();
      } else {
         String jugador = datos.jugador();
         boolean esMute = datos.tipo().equals("mute");
         Bukkit.getScheduler()
            .runTaskAsynchronously(
               this.plugin,
               () -> {
                  SanctionData datosFinales = datos;

                  try {
                     LinkedHashSet<UUID> candidatos = this.todosLosUuid(jugador);
                     Entry entry = null;

                     for (int intento = 0; intento < 6 && entry == null; intento++) {
                        Thread.sleep(400L);

                        for (UUID uuid : candidatos) {
                           entry = esMute ? Database.get().getMute(uuid, null, "__ALL__") : Database.get().getBan(uuid, null, "__ALL__");
                           if (entry != null) {
                              break;
                           }
                        }
                     }

                     if (entry != null) {
                        String razonReal = entry.getReason();
                        datosFinales = datos.conDatosReales(
                           entry.isPermanent() ? "Permanente" : entry.getDurationString(),
                           entry.isPermanent() ? "Nunca" : EmbedFactory.fechaRelativa(entry.getDateEnd()),
                           razonReal != null && !razonReal.isEmpty() ? razonReal : datos.razon()
                        );
                     } else {
                        this.plugin
                           .getLogger()
                           .warning(
                              "No se encontró en LiteBans la sanción recién aplicada a "
                                 + jugador
                                 + ". UUID probados: "
                                 + candidatos
                                 + ". El embed usará los datos de respaldo."
                           );
                     }
                  } catch (InterruptedException e) {
                     Thread.currentThread().interrupt();
                  } catch (Exception e) {
                     this.plugin
                        .getLogger()
                        .log(
                           Level.WARNING,
                           "Error consultando a LiteBans la duración real para " + jugador + ". Se usarán los datos de respaldo.",
                           e
                        );
                  }

                  logChannel.sendMessageEmbeds(this.embedFactory.buildSanctionEmbed(datosFinales)).queue();
               }
            );
      }
   }

   private void handleTestEmbed(SlashCommandInteractionEvent event) {
      Member member = event.getMember();
      ConfigurationSection permisos = this.plugin.getConfig().getConfigurationSection("permisos");
      List<String> adminRoles = permisos == null ? List.of() : permisos.getStringList("extra-admin-roles");
      List<String> testembedRoles = permisos == null ? List.of() : permisos.getStringList("testembed");
      boolean autorizado = member != null
         && member.getRoles().stream().map(ISnowflake::getId).anyMatch(id -> adminRoles.contains(id) || testembedRoles.contains(id));
      if (!autorizado) {
         event.reply(this.msg("sin-permiso", "❌ No tienes permiso para usar este comando.")).setEphemeral(true).queue();
      } else {
         String tipo = this.opt(event, "tipo");
         if (tipo == null || tipo.isEmpty()) {
            tipo = "ban";
         }

         boolean conDuracion = TIPOS_CON_DURACION_CONSULTABLE.contains(tipo);
         MessageEmbed embed = this.embedFactory
            .buildSanctionEmbed(
               new SanctionData(
                  tipo,
                  "JugadorEjemplo",
                  conDuracion ? "1 día" : "",
                  conDuracion ? EmbedFactory.fechaRelativa(System.currentTimeMillis() + 86400000L) : "",
                  "Ejemplo de razón para probar el formato",
                  conDuracion ? "Personalizada" : "",
                  member.getUser().getName(),
                  member.getAsMention()
               )
            );
         event.replyEmbeds(embed).setEphemeral(false).queue();
      }
   }

   private void handleHistory(SlashCommandInteractionEvent event) {
      String allowedChannelId = this.plugin.getConfig().getString("discord.command-channel-id", "");
      if (!event.getChannel().getId().equals(allowedChannelId)) {
         event.reply(this.msg("canal-incorrecto", "❌ Este comando solo puede usarse en el canal designado.")).setEphemeral(true).queue();
      } else {
         Member member = event.getMember();
         if (member != null && this.tienePermiso(member, "history")) {
            String jugador = this.opt(event, "jugador");
            if (jugador != null && !jugador.isEmpty()) {
               boolean publico = event.getOption("publico") != null && event.getOption("publico").getAsBoolean();
               event.deferReply(!publico).queue();
               Bukkit.getScheduler().runTaskAsynchronously(this.plugin, () -> {
                  try {
                     List<HistoryService.Registro> registros = this.historyService.obtenerHistorial(jugador, this.candidatosUuid(jugador), 100);
                     MessageEmbed embed = this.embedFactory.buildHistoryEmbed(jugador, registros, 0);
                     List<ActionRow> filas = this.botonesHistorial(jugador, 0, registros.size());
                     WebhookMessageCreateAction<Message> accion = event.getHook().sendMessageEmbeds(embed);
                     if (!filas.isEmpty()) {
                        accion = accion.setComponents(filas);
                     }

                     accion.queue();
                  } catch (Exception e) {
                     this.plugin.getLogger().log(Level.WARNING, "Error consultando el historial de " + jugador, e);
                     event.getHook().sendMessage("❌ No se pudo consultar el historial. Revisa la consola.").queue();
                  }
               });
            } else {
               event.reply("❌ Debes indicar un jugador.").setEphemeral(true).queue();
            }
         } else {
            event.reply(this.msg("sin-permiso", "❌ No tienes permiso para usar este comando.")).setEphemeral(true).queue();
         }
      }
   }

   private List<ActionRow> botonesHistorial(String jugador, int pagina, int total) {
      int paginas = (int)Math.ceil((double)total / this.embedFactory.historialPorPagina());
      if (paginas <= 1) {
         return List.of();
      } else {
         Button anterior = Button.secondary("hist:" + (pagina - 1) + ":" + jugador, "◀ Anterior").withDisabled(pagina <= 0);
         Button siguiente = Button.secondary("hist:" + (pagina + 1) + ":" + jugador, "Siguiente ▶").withDisabled(pagina >= paginas - 1);
         return List.of(ActionRow.of(anterior, siguiente));
      }
   }

   @Override
   public void onButtonInteraction(ButtonInteractionEvent event) {
      String id = event.getComponentId();
      if (id.startsWith("hist:")) {
         try {
            String[] partes = id.split(":", 3);
            int paginaPedida = Integer.parseInt(partes[1]);
            String jugador = partes[2];
            event.deferEdit().queue();
            Bukkit.getScheduler().runTaskAsynchronously(this.plugin, () -> {
               try {
                  List<HistoryService.Registro> registros = this.historyService.obtenerHistorial(jugador, this.candidatosUuid(jugador), 100);
                  int paginas = Math.max(1, (int)Math.ceil((double)registros.size() / this.embedFactory.historialPorPagina()));
                  int pagina = Math.max(0, Math.min(paginaPedida, paginas - 1));
                  MessageEmbed embed = this.embedFactory.buildHistoryEmbed(jugador, registros, pagina);
                  List<ActionRow> filas = this.botonesHistorial(jugador, pagina, registros.size());
                  event.getHook().editOriginalEmbeds(embed).setComponents(filas).queue();
               } catch (Exception e) {
                  this.plugin.getLogger().log(Level.WARNING, "Error paginando el historial de " + jugador, e);
               }
            });
         } catch (Exception e) {
            this.plugin.getLogger().log(Level.WARNING, "customId de historial inválido: " + id, e);
         }
      }
   }

   private void handleCheck(SlashCommandInteractionEvent event, boolean esMute) {
      String allowedChannelId = this.plugin.getConfig().getString("discord.command-channel-id", "");
      if (!event.getChannel().getId().equals(allowedChannelId)) {
         event.reply(this.msg("canal-incorrecto", "❌ Este comando solo puede usarse en el canal designado.")).setEphemeral(true).queue();
      } else {
         Member member = event.getMember();
         String permiso = esMute ? "checkmute" : "checkban";
         if (member != null && this.tienePermiso(member, permiso)) {
            String jugador = this.opt(event, "jugador");
            if (jugador != null && !jugador.isEmpty()) {
               boolean publico = event.getOption("publico") != null && event.getOption("publico").getAsBoolean();
               event.deferReply(!publico).queue();
               Bukkit.getScheduler().runTaskAsynchronously(this.plugin, () -> {
                  try {
                     Entry entry = null;

                     for (UUID uuid : this.todosLosUuid(jugador)) {
                        entry = esMute ? Database.get().getMute(uuid, null, "__ALL__") : Database.get().getBan(uuid, null, "__ALL__");
                        if (entry != null) {
                           break;
                        }
                     }

                     MessageEmbed embed = this.embedFactory.buildCheckEmbed(jugador, esMute, entry);
                     event.getHook().sendMessageEmbeds(embed).queue();
                  } catch (Exception e) {
                     this.plugin.getLogger().log(Level.WARNING, "Error consultando el estado de " + jugador, e);
                     event.getHook().sendMessage("❌ No se pudo consultar. Revisa la consola.").queue();
                  }
               });
            } else {
               event.reply("❌ Debes indicar un jugador.").setEphemeral(true).queue();
            }
         } else {
            event.reply(this.msg("sin-permiso", "❌ No tienes permiso para usar este comando.")).setEphemeral(true).queue();
         }
      }
   }

   private boolean tienePermiso(Member member, String commandName) {
      ConfigurationSection permisos = this.plugin.getConfig().getConfigurationSection("permisos");
      if (permisos == null) {
         return false;
      } else {
         List<String> misRoles = member.getRoles().stream().map(ISnowflake::getId).toList();
         List<String> adminRoles = permisos.getStringList("extra-admin-roles");
         if (adminRoles.stream().anyMatch(misRoles::contains)) {
            return true;
         } else {
            List<String> rolesPermitidos = permisos.getStringList(commandName);
            return rolesPermitidos.stream().anyMatch(misRoles::contains);
         }
      }
   }

   private String buildConsoleCommand(String commandName, String jugador, String duracion, String razon, boolean silencioso, boolean permanente, Boolean usarIp) {
      if (jugador == null) {
         return null;
      } else {
         String flag = silencioso ? "-s " : "";
         boolean ipEfectivo;
         if (usarIp != null) {
            ipEfectivo = usarIp;
         } else {
            ipEfectivo = this.plugin.getConfig().getString("litebans.comando-ban", "banip").equalsIgnoreCase("banip");
         }

         String banBase = ipEfectivo ? "banip" : "ban";
         String durParte = !permanente && duracion != null && !duracion.isEmpty() ? duracion + " " : "";
         String razonRemocion = razon != null && !razon.isEmpty() ? " " + razon : "";

         return switch (commandName) {
            case "ban" -> "litebans:" + banBase + " " + flag + jugador + " " + durParte + this.safe(razon);
            case "unban" -> "litebans:unban " + flag + jugador + razonRemocion;
            case "mute" -> "litebans:mute " + flag + jugador + " " + durParte + this.safe(razon);
            case "unmute" -> "litebans:unmute " + flag + jugador + razonRemocion;
            default -> null;
         };
      }
   }

   private String safe(String value) {
      return value == null ? "" : value;
   }

   private String opt(SlashCommandInteractionEvent event, String name) {
      OptionMapping mapping = event.getOption(name);
      return mapping == null ? null : mapping.getAsString();
   }

   private String msg(String path, String fallback) {
      return this.plugin.getConfig().getString("mensajes." + path, fallback);
   }
}
