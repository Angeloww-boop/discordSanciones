package com.tuservidor.discordsanciones.discord;

/** Datos que se muestran en el embed de una sanción. Un texto vacío significa "no aplica". */
public record SanctionData(
   String tipo, String jugador, String duracion, String expira, String razon, String modo, String staff, String staffMencion
) {
   SanctionData conDatosReales(String duracionReal, String expiraReal, String razonReal) {
      return new SanctionData(this.tipo, this.jugador, duracionReal, expiraReal, razonReal, this.modo, this.staff, this.staffMencion);
   }
}
