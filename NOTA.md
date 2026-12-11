# Nota de entrega

**Decisión:** el ViewModel deja de guardar una copia del `Robot` abierto (`detail`) y pasa a guardar solo fuentes de verdad (ronda completa, ids revisados, `selectedId` y filtro en `SavedStateHandle`); la lista visible y la ficha se derivan con `combine`. La validación de la API se movió a `FleetValidator` (DTO anulable → `Robot`) y se ejecuta antes de escribir SQLite.
**Síntoma:** al actualizar de A a B la ficha de G1-02 seguía mostrando Recepción 76 % (copia vieja), y la API se persistía sin validar (Gson acepta 145 o nulos).
**Prueba 1:** entrada ronda A → B; acción: abrir G1-02, reiniciar simulador con `b`, Actualizar; resultado: ficha muestra Ascensor · 22 % sin reabrirla. Con «Solo batería baja» activo la ficha no se cierra.
**Prueba 2:** entrada escenario `invalida`; acción: Actualizar; resultado: «Ronda rechazada: la batería de AMR-03 es 145 %, mayor al máximo de 100 %…», la lista sigue con la ronda B; cerrar el proceso y reabrir sin red muestra la ronda B.
