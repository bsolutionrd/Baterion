package com.baterion.app;

// Servicio que Shizuku ejecuta con identidad shell (sin root) para leer
// los wakelocks reales de dumpsys. destroy usa el código de transacción
// que espera Shizuku para terminar el proceso del servicio
// (id 16777114 + FIRST_CALL_TRANSACTION = transacción 16777115).
interface IWakelockService {
    void destroy() = 16777114;
    String wakelockDump() = 1;
}
