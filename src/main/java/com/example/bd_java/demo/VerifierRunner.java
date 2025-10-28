package com.example.bd_java.demo;


import org.springframework.boot.CommandLineRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.sql.Date;

@Component
public class VerifierRunner implements CommandLineRunner {

  private final JdbcTemplate jdbc;

  public VerifierRunner(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  // ---- Parámetros del caso de prueba (puedes cambiarlos si tu package exige otros) ----
  private static final long NRO_TARJETA     = 1311L;
  private static final long NRO_TRANSACCION = 1001L;
  private static final int  COD_TIPO        = 1;                   // 1 = AVANCE (ejemplo)
  private static final BigDecimal MONTO     = new BigDecimal("300000");
  private static final int  TOTAL_CUOTAS    = 4;
  private static final int  ID_SUCURSAL     = 10;
  private static final Date FECHA_TRX       = Date.valueOf("2025-10-20");

  @Override
  public void run(String... args) {
    try {
      System.out.println("\n=== Verificador E2 (Spring Boot + JDBC) ===");

      // 0) Limpieza del caso (por si lo ejecutaste antes)
      jdbc.update("DELETE FROM DETALLE_APORTE_SBIF WHERE nro_tarjeta=? AND nro_transaccion=?", NRO_TARJETA, NRO_TRANSACCION);
      jdbc.update("DELETE FROM DETALLE_PUNTOS_TARJETA_CATB WHERE nro_tarjeta=? AND nro_transaccion=?", NRO_TARJETA, NRO_TRANSACCION);
      jdbc.update("DELETE FROM CUOTA_TRANSAC_TARJETA_CLIENTE WHERE nro_tarjeta=? AND nro_transaccion=?", NRO_TARJETA, NRO_TRANSACCION);
      jdbc.update("DELETE FROM TRANSACCION_TARJETA_CLIENTE WHERE nro_tarjeta=? AND nro_transaccion=?", NRO_TARJETA, NRO_TRANSACCION);
      // Restablecer cupos del caso base (ajusta si tu BD tiene otros valores)
      jdbc.update("UPDATE TARJETA_CLIENTE SET cupo_disp_compra=900000, cupo_disp_sp_avance=900000 WHERE nro_tarjeta=?", NRO_TARJETA);

      // 1) Invocar tu package (PL/SQL)
      System.out.println("Invocando pkg_catb.registrar_transaccion(...)");
      jdbc.update(
        "BEGIN pkg_catb.registrar_transaccion(?,?,?,?,?,?,?); END;",
        NRO_TARJETA, NRO_TRANSACCION, COD_TIPO, MONTO, TOTAL_CUOTAS, ID_SUCURSAL, FECHA_TRX
      );
      System.out.println("✅ Package ejecutado. Triggers deberían haber generado cuotas/puntos/aporte y descontado cupo.\n");

      // 2) Verificaciones
      Integer cuotas = jdbc.queryForObject(
        "SELECT COUNT(*) FROM CUOTA_TRANSAC_TARJETA_CLIENTE WHERE nro_tarjeta=? AND nro_transaccion=?",
        Integer.class, NRO_TARJETA, NRO_TRANSACCION
      );
      must(cuotas != null && cuotas == TOTAL_CUOTAS, "Cantidad de cuotas incorrecta. Obtenidas: "+cuotas);

      BigDecimal sumaCuotas = jdbc.queryForObject(
        "SELECT COALESCE(SUM(valor_cuota),0) FROM CUOTA_TRANSAC_TARJETA_CLIENTE WHERE nro_tarjeta=? AND nro_transaccion=?",
        BigDecimal.class, NRO_TARJETA, NRO_TRANSACCION
      );
      BigDecimal montoTotal = jdbc.queryForObject(
        "SELECT monto_total_transaccion FROM TRANSACCION_TARJETA_CLIENTE WHERE nro_tarjeta=? AND nro_transaccion=?",
        BigDecimal.class, NRO_TARJETA, NRO_TRANSACCION
      );
      must(sumaCuotas != null && montoTotal != null && sumaCuotas.compareTo(montoTotal) == 0,
           "La suma de cuotas ("+sumaCuotas+") no iguala monto_total_transaccion ("+montoTotal+").");

      // Puntos (ejemplo esperado 150 si tu lógica es floor(300000/2000))
      Integer puntos = jdbc.query(
        "SELECT puntos_allthebest FROM DETALLE_PUNTOS_TARJETA_CATB WHERE nro_tarjeta=? AND nro_transaccion=?",
        rs -> rs.next() ? rs.getInt(1) : null,
        NRO_TARJETA, NRO_TRANSACCION
      );
      must(puntos != null && puntos == 150, "Puntos incorrectos. Obtenidos: "+puntos+" | Esperado: 150");

      // Aporte SBIF (ejemplo esperado 2400 si 0.8% sobre 300000)
      BigDecimal aporte = jdbc.query(
        "SELECT aporte_sbif FROM DETALLE_APORTE_SBIF WHERE nro_tarjeta=? AND nro_transaccion=?",
        rs -> rs.next() ? rs.getBigDecimal(1) : null,
        NRO_TARJETA, NRO_TRANSACCION
      );
      must(aporte != null && aporte.compareTo(new BigDecimal("2400")) == 0,
           "Aporte SBIF incorrecto. Obtenido: "+aporte+" | Esperado: 2400");

      // Cupo descontado (ejemplo: 900000 - 300000 = 600000 en cupo de compra para AVANCE)
      BigDecimal cupoCompra = jdbc.queryForObject(
        "SELECT cupo_disp_compra FROM TARJETA_CLIENTE WHERE nro_tarjeta=?",
        BigDecimal.class, NRO_TARJETA
      );
      must(cupoCompra != null && cupoCompra.compareTo(new BigDecimal("600000")) == 0,
           "Cupo de compra incorrecto. Obtenido: "+cupoCompra+" | Esperado: 600000");

      System.out.println("\n✅ TODAS LAS PRUEBAS PASARON. Tu Evaluación 2 funciona end-to-end.\n");

    } catch (Exception ex) {
      System.err.println("❌ Falla en verificación: " + ex.getMessage());
      ex.printStackTrace();
    }
  }

  private static void must(boolean condition, String messageIfFail) {
    if (!condition) throw new IllegalStateException(messageIfFail);
  }
}
