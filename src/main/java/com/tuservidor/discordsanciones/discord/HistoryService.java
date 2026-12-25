package com.tuservidor.discordsanciones.discord;

import com.tuservidor.discordsanciones.DiscordSanctionsPlugin;
import java.io.File;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;
import java.util.stream.Collectors;
import litebans.api.Database;
import org.bukkit.configuration.file.YamlConfiguration;

public class HistoryService {
   private final DiscordSanctionsPlugin plugin;

   public HistoryService(DiscordSanctionsPlugin plugin) {
      this.plugin = plugin;
   }

   private String prefijo() {
      try {
         File litebansDir = new File(this.plugin.getDataFolder().getParentFile(), "LiteBans");
         File cfg = new File(litebansDir, "config.yml");
         if (cfg.exists()) {
            YamlConfiguration y = YamlConfiguration.loadConfiguration(cfg);
            String p = y.getString("sql.table_prefix");
            if (p != null && !p.isEmpty()) {
               return p;
            }
         }
      } catch (Exception e) {
      }

      return "litebans_";
   }

   public List<UUID> resolverUuidsPorNombre(String nombre) {
      List<UUID> out = new ArrayList<>();
      if (nombre != null && !nombre.isEmpty()) {
         String sql = "SELECT DISTINCT uuid FROM " + this.prefijo() + "history WHERE LOWER(name) = LOWER(?)";

         try (PreparedStatement ps = Database.get().prepareStatement(sql)) {
            ps.setString(1, nombre);

            try (ResultSet rs = ps.executeQuery()) {
               while (rs.next()) {
                  UUID u = this.parseUuid(rs.getString("uuid"));
                  if (u != null && !out.contains(u)) {
                     out.add(u);
                  }
               }
            }
         } catch (Exception e) {
            this.plugin.getLogger().log(Level.WARNING, "No se pudo resolver el UUID de '" + nombre + "' desde el historial de LiteBans.", e);
         }

         return out;
      } else {
         return out;
      }
   }

   private UUID parseUuid(String s) {
      if (s != null && !s.isEmpty()) {
         try {
            if (s.length() == 32) {
               s = s.replaceFirst("(\\p{XDigit}{8})(\\p{XDigit}{4})(\\p{XDigit}{4})(\\p{XDigit}{4})(\\p{XDigit}{12})", "$1-$2-$3-$4-$5");
            }

            return UUID.fromString(s);
         } catch (Exception e) {
            return null;
         }
      } else {
         return null;
      }
   }

   public List<HistoryService.Registro> obtenerHistorial(String nombre, Collection<UUID> candidatos, int limite) {
      List<HistoryService.Registro> out = new ArrayList<>();
      LinkedHashSet<UUID> uuids = new LinkedHashSet<>();
      if (candidatos != null) {
         uuids.addAll(candidatos);
      }

      uuids.addAll(this.resolverUuidsPorNombre(nombre));
      if (uuids.isEmpty()) {
         return out;
      } else {
         List<String> formas = new ArrayList<>();

         for (UUID u : uuids) {
            formas.add(u.toString());
            formas.add(u.toString().replace("-", ""));
         }

         String pre = this.prefijo();
         this.consultarTabla(pre + "bans", "ban", true, true, formas, out, limite);
         this.consultarTabla(pre + "mutes", "mute", true, true, formas, out, limite);
         this.consultarTabla(pre + "warnings", "warn", true, true, formas, out, limite);
         this.consultarTabla(pre + "kicks", "kick", false, false, formas, out, limite);
         out.sort((a, b) -> Long.compare(b.time, a.time));
         return (List<HistoryService.Registro>)(out.size() > limite ? new ArrayList<>(out.subList(0, limite)) : out);
      }
   }

   private void consultarTabla(
      String tabla, String tipo, boolean tieneUntil, boolean tieneRemoved, List<String> formasUuid, List<HistoryService.Registro> out, int limite
   ) {
      String in = formasUuid.stream().map(s -> "?").collect(Collectors.joining(","));
      StringBuilder cols = new StringBuilder("reason, banned_by_name, time, active");
      if (tieneUntil) {
         cols.append(", until");
      }

      if (tieneRemoved) {
         cols.append(", removed_by_name, removed_by_reason");
      }

      String sql = "SELECT " + cols + " FROM " + tabla + " WHERE uuid IN (" + in + ") ORDER BY time DESC LIMIT " + Math.max(1, limite);

      try (PreparedStatement ps = Database.get().prepareStatement(sql)) {
         int i = 1;

         for (String forma : formasUuid) {
            ps.setString(i++, forma);
         }

         try (ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
               HistoryService.Registro r = new HistoryService.Registro();
               r.tipo = tipo;
               r.reason = rs.getString("reason");
               r.staff = rs.getString("banned_by_name");
               r.time = rs.getLong("time");
               r.active = rs.getBoolean("active");
               r.until = tieneUntil ? rs.getLong("until") : r.time;
               if (tieneRemoved) {
                  r.removedBy = rs.getString("removed_by_name");
                  r.removedReason = rs.getString("removed_by_reason");
               }

               out.add(r);
            }
         }
      } catch (Exception e) {
         this.plugin
            .getLogger()
            .log(
               Level.WARNING,
               "No se pudo consultar el historial en la tabla '" + tabla + "'. Verifica el prefijo de tablas de LiteBans (sql.table_prefix).",
               e
            );
      }
   }

   public static class Registro {
      public String tipo;
      public String reason;
      public String staff;
      public long time;
      public long until;
      public boolean active;
      public String removedBy;
      public String removedReason;
   }
}
