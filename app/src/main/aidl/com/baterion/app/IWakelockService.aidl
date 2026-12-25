package com.baterion.app;

// Servicio que Shizuku ejecuta con identidad shell (sin root) para leer
// los wakelocks reales de dumpsys. destroy usa el código de transacción
// que espera Shizuku para terminar el proceso del servicio
// (id 16777114 + FIRST_CALL_TRANSACTION = transacción 16777115).
interface IWakelockService {
    void destroy() = 16777114;
    String wakelockDump() = 1;
    // Comando de una lista blanca cerrada (2.2.0): conceder a Baterion
    // WRITE_SECURE_SETTINGS y escribir/leer las claves de protección de
    // batería de Samsung y el modo de paso. Nada más se ejecuta.
    String runWhitelisted(String command) = 2;
}
