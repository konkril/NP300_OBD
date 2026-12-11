# Navara OBD

App Android liviana (sin librerías externas) para la radio TS20 (en realidad Android 9 / SDK 28; la app acepta desde Android 8) que lee el
**Veepeak OBDCheck BLE** de la Nissan NP300 Frontier D23 YD25DDTi y muestra el motor en vivo.

## Qué hace
- **8 indicadores grandes**: RPM, velocidad, temperatura del motor, batería, turbo (bar), carga, acelerador, aire de admisión.
- **MÁS DATOS**: todo lo que la ECU entregue: MAF, presión del riel, EGR, presión atmosférica, consumo, tiempo de motor, km con check engine, etc. Lo que la ECU no tiene aparece como "no lo da la ECU".
- **CÓDIGOS**: lee los códigos guardados y pendientes con su descripción en español, y los borra después de pedir confirmación.
- **Alertas** (banner rojo/ámbar, pitido y notificación): motor caliente, alternador que no carga, batería baja, sobrecarga, RPM altas, sobrepresión del turbo, aire caliente, aceite caliente, check engine encendido. Los umbrales se cambian en **AJUSTES**.
- **Widget** para Car Launcher o el escritorio: RPM, km/h, °C, voltios, turbo y la alerta activa. Se pone rojo si hay peligro.
- **Registro de cada viaje**: un CSV con una fila por segundo y un `_eventos.txt` con alertas, códigos y un resumen del viaje. Se copian a `Descargas/NavaraOBD`.
- Corre como servicio: se reconecta solo cuando pones el contacto y cierra el viaje cuando lo apagas.

## Compilar (igual que tu fork de URL Radio)
1. Crea un repo nuevo en GitHub (ej. `konkril/NavaraOBD`) y sube todo el contenido de esta carpeta, incluida la carpeta oculta `.github`.
2. En **Actions**, el flujo `build-debug` compila solo. Descarga el artefacto `NavaraOBD-debug` y saca el APK del zip.
3. Instala el APK en la radio. Usa siempre la misma llave (`app/navara-debug.jks`), así cada versión nueva se instala encima de la anterior.

## Primer uso
1. Conecta el Veepeak al puerto OBD (debajo del volante) y pon el contacto en ON.
2. Abre **Navara OBD** y acepta los permisos (también Almacenamiento, para los registros). Android 9 pide **Ubicación** para buscar equipos BLE, y la ubicación del sistema tiene que estar encendida.
3. Toca **VEEPEAK** y elige el que tiene ★ (no se empareja desde los ajustes de Bluetooth: lo hace la app).
4. Pon el widget en Car Launcher si lo acepta.

## Subir registros al Drive para el análisis
- **REGISTROS** → toca un viaje (o **Compartir todos**) → **Drive**, a una carpeta `NavaraOBD`.
- Si la radio no tiene Drive, los archivos están en `Descargas/NavaraOBD`: pásalos al teléfono y súbelos desde ahí.
- Con eso puedo revisar temperaturas, carga del alternador, turbo y códigos, y ajustar los umbrales a tu motor.

## Notas
- Tus umbrales iniciales: refrigerante 103 °C (aviso) / 108 °C (peligro), alternador < 13.2 V, turbo > 1.40 bar. Se ajustan después de ver los registros reales.
- Antes de borrar códigos, apaga el motor y deja el contacto en ON. Si la falla sigue, el código vuelve.
- El Veepeak consume poco, pero si la camioneta va a quedarse parada varios días, desconéctalo.
