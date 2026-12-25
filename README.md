# DiscordSanciones

Plugin de Minecraft con un bot de Discord integrado para aplicar sanciones de LiteBans.

## Requisitos
- Paper o Spigot 1.20+
- Java 17+
- LiteBans

## Instalación
1. Copia `DiscordSanciones.jar` en `plugins/`, inicia el servidor y apágalo.
2. Edita `plugins/DiscordSanciones/config.yml` (token, IDs del servidor, canales y roles).
3. Inicia el servidor y prueba `/testembed` en Discord.

El `config.yml` de este repositorio es la plantilla. Nunca subas uno con el token real.

## Banear y mutear
`/ban` y `/mute` piden un **modo**:
- **📋 Template**: eliges un template de LiteBans, que decide la duración.
- **✏️ Personalizada**: razón libre y `duracion` (`1d`, `12h`, `30m`). Sin duración es permanente.

## Actualizar desde la 1.0
- `/bancustom` y `/mutecustom` ya no existen. Los roles de `permisos.ban` y `permisos.mute` pueden usar ambos modos.
- Los embeds se configuran ahora en `embed-sancion` y `embed-historial`; las secciones antiguas `embed` y `embed-history` se ignoran.

## Compilar
`mvn package` (Java 17+) genera `target/DiscordSanciones.jar`.
