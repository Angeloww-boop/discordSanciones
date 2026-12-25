package com.tuservidor.discordsanciones.discord;

import com.tuservidor.discordsanciones.DiscordSanctionsPlugin;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.MessageEmbed;
import java.awt.Color;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.time.Instant;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import litebans.api.Entry;
import org.bukkit.configuration.ConfigurationSection;

public class EmbedFactory {
   private static final String SANCION = "embed-sancion.";
   private final DiscordSanctionsPlugin plugin;

   public EmbedFactory(DiscordSanctionsPlugin plugin) {
      this.plugin = plugin;
   }

   /**
    * Embed de una sanción, según la sección "embed-sancion". Lo que falte en el config.yml del
    * servidor se toma del config.yml incluido en el jar (valores por defecto de Bukkit).
    */
   public MessageEmbed buildSanctionEmbed(SanctionData datos) {
      EmbedBuilder builder = new EmbedBuilder();
      String tipo = datos.tipo().toLowerCase(Locale.ROOT);
      Map<String, String> valores = new LinkedHashMap<>();
      valores.put("%emoji%", this.sancionCfg("tipos." + tipo + ".emoji"));
      valores.put("%type%", this.sancionCfg("tipos." + tipo + ".nombre"));
      valores.put("%player%", datos.jugador());
      valores.put("%duration%", datos.duracion());
      valores.put("%expires%", datos.expira());
      valores.put("%mode%", datos.modo());
      valores.put("%staff%", datos.staff());
      valores.put("%staff_mention%", datos.staffMencion());
      valores.put("%reason%", datos.razon() != null && !datos.razon().isEmpty() ? datos.razon() : "Sin especificar");

      builder.setTitle(this.recortar(this.reemplazar(this.sancionCfg("titulo"), valores), MessageEmbed.TITLE_MAX_LENGTH));
      builder.setDescription(this.recortar(this.reemplazar(this.sancionCfg("descripcion"), valores), MessageEmbed.DESCRIPTION_MAX_LENGTH));
      builder.setColor(this.decodeColor(this.sancionCfg("tipos." + tipo + ".color"), "#E74C3C"));

      for (Map<?, ?> campo : this.plugin.getConfig().getMapList(SANCION + "campos")) {
         String plantilla = String.valueOf(campo.get("valor"));
         // Un campo sin dato (p. ej. la duración de un unban) no se muestra.
         if (valores.entrySet().stream().noneMatch(v -> plantilla.contains(v.getKey()) && v.getValue().isEmpty())) {
            builder.addField(
               this.recortar(this.reemplazar(String.valueOf(campo.get("nombre")), valores), MessageEmbed.TITLE_MAX_LENGTH),
               this.recortar(this.reemplazar(plantilla, valores), MessageEmbed.VALUE_MAX_LENGTH),
               Boolean.TRUE.equals(campo.get("en-linea"))
            );
         }
      }

      String pie = this.sancionCfg("pie");
      if (!pie.isEmpty()) {
         String icono = this.sancionCfg("pie-icono-url");
         builder.setFooter(this.reemplazar(pie, valores), icono.isEmpty() ? null : icono);
      }

      this.ponerMiniatura(builder, datos.jugador());
      if (this.plugin.getConfig().getBoolean(SANCION + "mostrar-fecha")) {
         builder.setTimestamp(Instant.now());
      }

      return builder.build();
   }

   /** Fecha en formato de Discord: cada usuario la ve en su zona horaria, con cuenta regresiva. */
   static String fechaRelativa(long millis) {
      long segundos = millis / 1000L;
      return "<t:" + segundos + ":f>\n<t:" + segundos + ":R>";
   }

   private String sancionCfg(String ruta) {
      String v = this.plugin.getConfig().getString(SANCION + ruta);
      return v == null ? "" : v;
   }

   private String reemplazar(String texto, Map<String, String> valores) {
      for (Map.Entry<String, String> v : valores.entrySet()) {
         texto = texto.replace(v.getKey(), v.getValue());
      }

      return texto;
   }

   /** Discord rechaza el embed entero si un texto supera su límite. */
   private String recortar(String texto, int maximo) {
      return texto.length() <= maximo ? texto : texto.substring(0, maximo - 1) + "…";
   }

   private void ponerMiniatura(EmbedBuilder builder, String jugador) {
      String url = this.sancionCfg("miniatura-url");
      if (!url.isEmpty()) {
         builder.setThumbnail(url.replace("%player%", URLEncoder.encode(jugador, StandardCharsets.UTF_8)));
      }
   }

   public MessageEmbed buildHistoryEmbed(String jugador, List<HistoryService.Registro> registros, int pagina, int porPagina) {
      ConfigurationSection cfg = this.plugin.getConfig().getConfigurationSection("embed-history");
      EmbedBuilder builder = new EmbedBuilder();
      String title = this.cfgStr(cfg, "title", "📋 Historial de sanciones · %player%");
      builder.setTitle(title.replace("%player%", jugador));
      this.ponerMiniatura(builder, jugador);
      if (registros != null && !registros.isEmpty()) {
         int total = registros.size();
         int totalPaginas = Math.max(1, (int)Math.ceil((double)total / (double)porPagina));
         int p = Math.max(0, Math.min(pagina, totalPaginas - 1));
         int desde = p * porPagina;
         int hasta = Math.min(desde + porPagina, total);
         SimpleDateFormat fmt = new SimpleDateFormat(this.cfgStr(cfg, "date-format", "dd/MM/yyyy HH:mm"));
         String lineFmt = this.cfgStr(cfg, "line", "%emoji% **%type%** · %reason%\n└ %duration% · por %staff% · %date% · %status%");
         StringBuilder sb = new StringBuilder();

         for (int i = desde; i < hasta; i++) {
            sb.append(this.formatearRegistro(registros.get(i), fmt, lineFmt, cfg).trim()).append("\n\n");
         }

         builder.setDescription(sb.toString().trim());
         builder.setColor(this.decodeColor(this.cfgStr(cfg, "color", "#E67E22"), "#E67E22"));
         builder.setFooter(
            this.cfgStr(cfg, "footer", "Página %page%/%pages% · %total% sanción(es) en total")
               .replace("%page%", String.valueOf(p + 1))
               .replace("%pages%", String.valueOf(totalPaginas))
               .replace("%total%", String.valueOf(total))
         );
         if (cfg == null || cfg.getBoolean("show-timestamp", true)) {
            builder.setTimestamp(Instant.now());
         }

         return builder.build();
      } else {
         builder.setDescription(this.cfgStr(cfg, "empty", "✅ Este jugador no tiene sanciones registradas.").replace("%player%", jugador));
         builder.setColor(this.decodeColor(this.cfgStr(cfg, "empty-color", "#2ECC71"), "#2ECC71"));
         return builder.build();
      }
   }

   private String cfgStr(ConfigurationSection cfg, String path, String fallback) {
      if (cfg == null) {
         return fallback;
      } else {
         String v = cfg.getString(path);
         return v == null ? fallback : v;
      }
   }

   private Color decodeColor(String hex, String fallback) {
      try {
         return Color.decode(hex);
      } catch (Exception e) {
         return Color.decode(fallback);
      }
   }

   public MessageEmbed buildCheckEmbed(String jugador, boolean esMute, Entry entry) {
      EmbedBuilder builder = new EmbedBuilder();
      String etiqueta = esMute ? "mute" : "ban";
      this.ponerMiniatura(builder, jugador);
      String emoji = esMute ? "🔇" : "🔨";
      if (entry == null) {
         builder.setTitle("✅ Estado de " + etiqueta + " · " + jugador);
         builder.setDescription("Este jugador **no tiene un " + etiqueta + " activo**.");
         builder.setColor(Color.decode("#2ECC71"));
         builder.setTimestamp(Instant.now());
         return builder.build();
      } else {
         builder.setTitle(emoji + " " + etiqueta.toUpperCase(Locale.ROOT) + " activo · " + jugador);
         builder.setColor(Color.decode(esMute ? "#3498DB" : "#E74C3C"));
         String razon = entry.getReason() != null && !entry.getReason().isEmpty() ? entry.getReason() : "Sin especificar";
         String duracion = entry.isPermanent() ? "Permanente" : entry.getDurationString();
         String staff = entry.getExecutorName() != null && !entry.getExecutorName().isEmpty() ? entry.getExecutorName() : "Desconocido";
         String fecha = "<t:" + entry.getDateStart() / 1000L + ":f>";
         builder.addField("⏳ Duración", duracion, true);
         builder.addField("📅 Expira", entry.isPermanent() ? "Nunca" : fechaRelativa(entry.getDateEnd()), true);
         builder.addField("🕒 Desde", fecha, true);
         builder.addField("📝 Razón", this.recortar(razon, MessageEmbed.VALUE_MAX_LENGTH), false);
         builder.addField("🛡️ Staff", staff, true);
         if (entry.hasTemplate() && entry.getTemplateName() != null) {
            builder.addField("📋 Template", entry.getTemplateName(), true);
         }

         builder.setTimestamp(Instant.now());
         return builder.build();
      }
   }

   private String formatearRegistro(HistoryService.Registro r, SimpleDateFormat fmt, String lineFmt, ConfigurationSection cfg) {
      String tipoUpper = r.tipo == null ? "?" : r.tipo.toUpperCase(Locale.ROOT);
      String razon = r.reason != null && !r.reason.isEmpty() ? r.reason : "Sin razón";
      String staff = r.staff != null && !r.staff.isEmpty() ? r.staff : "Desconocido";
      String fecha = fmt.format(new Date(r.time));
      String duracion;
      if ("kick".equals(r.tipo)) {
         duracion = "—";
      } else if (r.until < 0L) {
         duracion = "Permanente";
      } else {
         duracion = this.formatearDuracion(r.until - r.time);
      }

      return lineFmt.replace("%emoji%", this.emojiDe(r.tipo, cfg))
         .replace("%type%", tipoUpper)
         .replace("%reason%", razon)
         .replace("%duration%", duracion)
         .replace("%staff%", staff)
         .replace("%date%", fecha)
         .replace("%status%", this.estadoDe(r, cfg));
   }

   private String emojiDe(String tipo, ConfigurationSection cfg) {
      String def = switch (tipo == null ? "" : tipo) {
         case "ban" -> "🔨";
         case "mute" -> "🔇";
         case "warn" -> "⚠️";
         case "kick" -> "👢";
         default -> "•";
      };
      ConfigurationSection emojis = cfg == null ? null : cfg.getConfigurationSection("emojis");
      return emojis != null && tipo != null ? emojis.getString(tipo, def) : def;
   }

   private String estadoDe(HistoryService.Registro r, ConfigurationSection cfg) {
      ConfigurationSection st = cfg == null ? null : cfg.getConfigurationSection("status");
      if (r.removedBy != null && !r.removedBy.isEmpty()) {
         String plantilla = st == null ? "❌ Removida por %removed_by%" : st.getString("removed", "❌ Removida por %removed_by%");
         String razonRetiro = r.removedReason != null && !r.removedReason.isEmpty() ? r.removedReason : "sin razón";
         return plantilla.replace("%removed_by%", r.removedBy).replace("%removed_reason%", razonRetiro);
      } else if (r.active) {
         return st == null ? "🟢 Activa" : st.getString("active", "🟢 Activa");
      } else {
         return st == null ? "⌛ Expirada" : st.getString("expired", "⌛ Expirada");
      }
   }

   private String formatearDuracion(long ms) {
      if (ms <= 0L) {
         return "—";
      } else {
         long segundos = ms / 1000L;
         long dias = segundos / 86400L;
         long horas = segundos % 86400L / 3600L;
         long minutos = segundos % 3600L / 60L;
         StringBuilder sb = new StringBuilder();
         if (dias > 0L) {
            sb.append(dias).append("d ");
         }

         if (horas > 0L) {
            sb.append(horas).append("h ");
         }

         if (minutos > 0L && dias == 0L) {
            sb.append(minutos).append("m");
         }

         String out = sb.toString().trim();
         return out.isEmpty() ? "<1m" : out;
      }
   }
}
