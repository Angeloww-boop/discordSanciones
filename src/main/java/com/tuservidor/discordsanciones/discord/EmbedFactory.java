package com.tuservidor.discordsanciones.discord;

import com.tuservidor.discordsanciones.DiscordSanctionsPlugin;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.MessageEmbed;
import java.awt.Color;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import litebans.api.Entry;

public class EmbedFactory {
   private static final String SANCION = "embed-sancion.";
   private static final String HISTORIAL = "embed-historial.";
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

   /** Sanciones por página de /history (sección "embed-historial"), entre 1 y 10. */
   public int historialPorPagina() {
      return Math.max(1, Math.min(10, this.plugin.getConfig().getInt(HISTORIAL + "por-pagina")));
   }

   public MessageEmbed buildHistoryEmbed(String jugador, List<HistoryService.Registro> registros, int pagina) {
      EmbedBuilder builder = new EmbedBuilder();
      builder.setTitle(this.historialCfg("titulo").replace("%player%", jugador));
      this.ponerMiniatura(builder, jugador);
      if (this.plugin.getConfig().getBoolean(HISTORIAL + "mostrar-fecha")) {
         builder.setTimestamp(Instant.now());
      }

      if (registros == null || registros.isEmpty()) {
         builder.setDescription(this.historialCfg("vacio").replace("%player%", jugador));
         builder.setColor(this.decodeColor(this.historialCfg("colores.limpio"), "#2ECC71"));
         return builder.build();
      }

      int porPagina = this.historialPorPagina();
      int total = registros.size();
      int totalPaginas = (total + porPagina - 1) / porPagina;
      int p = Math.max(0, Math.min(pagina, totalPaginas - 1));
      boolean algunaActiva = registros.stream().anyMatch(this::estaActiva);

      builder.setDescription(this.historialCfg("descripcion").replace("%summary%", this.resumen(registros)).replace("%player%", jugador));
      builder.setColor(
         algunaActiva
            ? this.decodeColor(this.historialCfg("colores.con-activa"), "#E74C3C")
            : this.decodeColor(this.historialCfg("colores.sin-activa"), "#F39C12")
      );
      for (HistoryService.Registro r : registros.subList(p * porPagina, Math.min((p + 1) * porPagina, total))) {
         Map<String, String> valores = this.valoresDe(r);
         builder.addField(
            this.recortar(this.reemplazar(this.historialCfg("sancion.nombre"), valores), MessageEmbed.TITLE_MAX_LENGTH),
            this.recortar(this.reemplazar(this.historialCfg("sancion.valor"), valores), 500),
            false
         );
      }

      builder.setFooter(
         this.historialCfg("pie")
            .replace("%page%", String.valueOf(p + 1))
            .replace("%pages%", String.valueOf(totalPaginas))
            .replace("%total%", String.valueOf(total))
      );
      return builder.build();
   }

   private String historialCfg(String ruta) {
      String v = this.plugin.getConfig().getString(HISTORIAL + ruta);
      return v == null ? "" : v;
   }

   /** Recuento por tipo, omitiendo los tipos sin sanciones. */
   private String resumen(List<HistoryService.Registro> registros) {
      StringBuilder sb = new StringBuilder();
      for (String tipo : List.of("ban", "mute", "warn", "kick")) {
         long cuantas = registros.stream().filter(r -> tipo.equals(r.tipo)).count();
         if (cuantas > 0L) {
            sb.append(sb.length() == 0 ? "" : this.historialCfg("resumen-separador"));
            sb.append(
               this.historialCfg("resumen")
                  .replace("%emoji%", this.historialCfg("tipos." + tipo + ".emoji"))
                  .replace("%count%", String.valueOf(cuantas))
                  .replace("%type%", this.historialCfg("tipos." + tipo + (cuantas == 1L ? ".nombre" : ".plural")))
            );
         }
      }

      return sb.toString();
   }

   private boolean estaActiva(HistoryService.Registro r) {
      // LiteBans puede tardar en desmarcar una sanción vencida, así que también se mira la fecha.
      return !"kick".equals(r.tipo) && r.active && (r.until <= 0L || r.until > System.currentTimeMillis());
   }

   private Map<String, String> valoresDe(HistoryService.Registro r) {
      String estado;
      if (r.removedBy != null && !r.removedBy.isEmpty()) {
         estado = "retirada";
      } else if ("kick".equals(r.tipo)) {
         estado = "kick";
      } else {
         estado = this.estaActiva(r) ? "activa" : "expirada";
      }

      String duracion = "—";
      if (!"kick".equals(r.tipo)) {
         duracion = r.until <= 0L ? "Permanente" : this.formatearDuracion(r.until - r.time);
      }

      long segundos = r.time / 1000L;
      Map<String, String> valores = new LinkedHashMap<>();
      valores.put("%status%", this.historialCfg("estados." + estado));
      valores.put("%emoji%", this.historialCfg("tipos." + r.tipo + ".emoji"));
      valores.put("%type%", this.historialCfg("tipos." + r.tipo + ".nombre"));
      valores.put("%duration%", duracion);
      valores.put("%date%", "<t:" + segundos + ":d>");
      valores.put("%ago%", "<t:" + segundos + ":R>");
      valores.put("%removed_by%", r.removedBy == null ? "" : r.removedBy);
      valores.put("%removed_reason%", this.recortar(this.oPorDefecto(r.removedReason, "sin razón"), 100));
      valores.put("%staff%", this.oPorDefecto(r.staff, "Desconocido"));
      valores.put("%reason%", this.recortar(this.oPorDefecto(r.reason, "Sin razón"), 200));
      return valores;
   }

   private String oPorDefecto(String valor, String porDefecto) {
      return valor == null || valor.isEmpty() ? porDefecto : valor;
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
