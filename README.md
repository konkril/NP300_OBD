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

## Registros en el Drive (automático)
Al terminar cada viaje la app envía el CSV y el `_eventos.txt` a la carpeta **NavaraOBD** de tu Google Drive
mediante el script `drive/NavaraOBD_Drive.gs` (las instrucciones están dentro del archivo). Si no hay internet
quedan en cola y se suben en el próximo viaje. El enlace del script se guarda como secreto `DRIVE_URL` del repo
o en **AJUSTES**.

## Consumo de combustible (galones, km, RD$)
La ECU de la YD25 no entrega consumo, así que se **estima** con carga y RPM. Indicador en galones/hora y barra de
viaje con km, galones, km/gal, RD$ (precio por defecto RD$ 322/gal, editable) y el odómetro si lo configuras.
Para afinarlo: compara los galones reales entre dos llenados con los de la app y ajusta el factor de calibración.

## Explorar sensores (como Car Scanner)
En **MÁS DATOS → EXPLORAR SENSORES**, con el motor encendido y detenido. Pregunta qué módulos responden, el modo 09
(VIN, calibración) y los identificadores propios de Nissan (servicios 21 y 22). Solo lee. El resultado se sube al
Drive para convertir lo encontrado en indicadores nuevos.

## GPS
Cada fila del registro incluye latitud, longitud, velocidad GPS y altura, para comparar con el velocímetro y ver
dónde pasó cada alerta.

## Notas
- Tus umbrales iniciales: refrigerante 103 °C (aviso) / 108 °C (peligro), alternador < 13.2 V, turbo > 1.40 bar. Se ajustan después de ver los registros reales.
- Antes de borrar códigos, apaga el motor y deja el contacto en ON. Si la falla sigue, el código vuelve.
- El Veepeak consume poco, pero si la camioneta va a quedarse parada varios días, desconéctalo.
