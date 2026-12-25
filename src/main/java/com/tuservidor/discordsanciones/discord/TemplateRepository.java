package com.tuservidor.discordsanciones.discord;

import com.tuservidor.discordsanciones.DiscordSanctionsPlugin;
import java.io.File;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

public class TemplateRepository {
   private final DiscordSanctionsPlugin plugin;
   private Map<String, List<String>> templatesPorTipo = new LinkedHashMap<>();
   private long ultimaModificacion = -1L;
   private File archivo;
   private boolean avisoArchivoFaltante = false;

   public TemplateRepository(DiscordSanctionsPlugin plugin) {
      this.plugin = plugin;
   }

   private File resolverArchivo() {
      String rutaConfig = this.plugin.getConfig().getString("litebans.templates-file", "");
      if (rutaConfig != null && !rutaConfig.isEmpty()) {
         return new File(rutaConfig);
      } else {
         File pluginsDir = this.plugin.getDataFolder().getParentFile();
         return new File(pluginsDir, "LiteBans" + File.separator + "templates.yml");
      }
   }

   public synchronized void refrescarSiCambio() {
      File f = this.resolverArchivo();
      if (f != null && f.exists()) {
         this.avisoArchivoFaltante = false;
         long mod = f.lastModified();
         boolean mismoArchivo = f.equals(this.archivo);
         if (!mismoArchivo || mod != this.ultimaModificacion || this.templatesPorTipo.isEmpty()) {
            this.cargar(f);
            this.archivo = f;
            this.ultimaModificacion = mod;
         }
      } else {
         if (!this.avisoArchivoFaltante) {
            this.plugin
               .getLogger()
               .warning(
                  "No se encontró el templates.yml de LiteBans en: "
                     + (f == null ? "(ruta nula)" : f.getAbsolutePath())
                     + ". El autocompletado de Discord usará las razones de config.yml como respaldo."
               );
            this.avisoArchivoFaltante = true;
         }

         this.archivo = f;
         this.ultimaModificacion = -1L;
         this.templatesPorTipo = new LinkedHashMap<>();
      }
   }

   private void cargar(File f) {
      try {
         YamlConfiguration yaml = YamlConfiguration.loadConfiguration(f);
         Map<String, List<String>> nuevo = new LinkedHashMap<>();
         nuevo.put("ban", this.leerNombres(yaml, "ban-templates"));
         nuevo.put("mute", this.leerNombres(yaml, "mute-templates"));
         nuevo.put("warn", this.leerNombres(yaml, "warn-templates"));
         nuevo.put("kick", this.leerNombres(yaml, "kick-templates"));
         this.templatesPorTipo = nuevo;
         this.plugin
            .getLogger()
            .info(
               "Templates de LiteBans cargados para autocompletado -> ban="
                  + nuevo.get("ban").size()
                  + ", mute="
                  + nuevo.get("mute").size()
                  + ", warn="
                  + nuevo.get("warn").size()
                  + ", kick="
                  + nuevo.get("kick").size()
            );
      } catch (Exception e) {
         this.plugin
            .getLogger()
            .log(
               Level.WARNING, "No se pudo leer el templates.yml de LiteBans (" + f.getAbsolutePath() + "). Se usará config.yml como respaldo.", e
            );
         this.templatesPorTipo = new LinkedHashMap<>();
      }
   }

   private List<String> leerNombres(YamlConfiguration yaml, String seccion) {
      ConfigurationSection cs = yaml.getConfigurationSection(seccion);
      return cs == null ? List.of() : List.copyOf(cs.getKeys(false));
   }

   private String tipoDe(String commandName) {
      String nombre = commandName.toLowerCase(Locale.ROOT);

      return switch (nombre) {
         case "ban", "tempban" -> "ban";
         case "mute", "tempmute" -> "mute";
         case "warn" -> "warn";
         case "kick" -> "kick";
         default -> null;
      };
   }

   public List<String> templatesPara(String commandName) {
      this.refrescarSiCambio();
      String tipo = this.tipoDe(commandName);
      return tipo == null ? List.of() : this.templatesPorTipo.getOrDefault(tipo, List.of());
   }
}
