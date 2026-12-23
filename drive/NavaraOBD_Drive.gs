/**
 * Navara OBD → Google Drive
 * Recibe los registros que envía la app y los guarda en la carpeta "NP300_OBD" de tu Drive.
 *
 * Instalación (una sola vez, desde la PC):
 *  1. Entra a https://script.google.com → Nuevo proyecto. Borra lo que trae y pega este archivo.
 *  2. Cambia CLAVE por la clave secreta que te di (la misma que va al final del enlace).
 *  3. Ejecuta la función ordenarArchivosViejos (botón ▶). Google pedirá permisos: acéptalos.
 *  4. Implementar → Nueva implementación → tipo "Aplicación web":
 *       Ejecutar como: Yo · Quién tiene acceso: Cualquier usuario → Implementar.
 *  5. Copia la URL que termina en /exec y agrégale ?token=CLAVE
 *     Ese enlace completo va en GitHub → Settings → Secrets and variables → Actions → DRIVE_URL.
 *
 * Actualizar (cuando cambie este archivo): pega el código nuevo, Ctrl+S, ejecuta probarLlenados
 * (acepta permisos) y luego Implementar → Gestionar implementaciones → ✏️ → Versión: "Nueva versión"
 * → Implementar. Así se mantiene el mismo enlace y no hay que tocar GitHub.
 */
const CLAVE = 'PON_AQUI_TU_CLAVE';   // no la guardes aquí: este repo es público
const CARPETA = 'NP300_OBD';

function carpeta_() {
  const it = DriveApp.getFoldersByName(CARPETA);
  return it.hasNext() ? it.next() : DriveApp.createFolder(CARPETA);
}

/** La app envía cada archivo aquí (POST ?token=...&name=...). */
function doPost(e) {
  if (!e || !e.parameter || e.parameter.token !== CLAVE) return ContentService.createTextOutput('NO');
  const nombre = String(e.parameter.name || ('navara_' + Date.now() + '.txt')).replace(/[\\/]/g, '_');
  if (!/^navara_[\w.-]+$/.test(nombre)) return ContentService.createTextOutput('NO');
  const dir = carpeta_();
  const viejos = dir.getFilesByName(nombre);        // si se reenvía, se reemplaza
  while (viejos.hasNext()) viejos.next().setTrashed(true);
  const tipo = nombre.endsWith('.csv') ? 'text/csv' : 'text/plain';
  let texto = e.postData ? e.postData.contents : '';
  if (e.parameter.gz === '1') {                      // v1.8+: llega comprimido (gzip en base64)
    const gz = Utilities.newBlob(Utilities.base64Decode(texto), 'application/x-gzip', nombre + '.gz');
    texto = Utilities.ungzip(gz).getDataAsString('UTF-8');
  }
  dir.createFile(nombre, texto, tipo);
  return ContentService.createTextOutput('OK');
}

const HOJA = 'Tabla de Registro de Vehículos';   // tu hoja de Flota Pro RD
const VEHICULO = 'Nissan Frontier';

/**
 * Sin parámetros: prueba de que el enlace funciona.
 * ?token=...&action=llenados → últimas cargas de combustible de la Frontier (para calibrar la app).
 */
function doGet(e) {
  const p = (e && e.parameter) || {};
  if (p.action === 'llenados') {
    if (p.token !== CLAVE) return ContentService.createTextOutput('NO');
    return ContentService.createTextOutput(JSON.stringify({ ok: true, v: 2, llenados: llenados_(10), aceite: aceite_() }))
      .setMimeType(ContentService.MimeType.JSON);
  }
  return ContentService.createTextOutput('Navara OBD listo · carpeta: ' + CARPETA);
}

function llenados_(n) {
  const it = DriveApp.getFilesByName(HOJA);
  if (!it.hasNext()) return [];
  const sh = SpreadsheetApp.open(it.next()).getSheetByName('Historial');
  const v = sh.getDataRange().getValues();
  const h = v[0].map(function (x) { return String(x).trim().toLowerCase(); });
  const c = function (name) { return h.indexOf(name); };
  const iF = c('fecha'), iV = c('vehículo'), iT = c('tipo'), iM = c('monto'), iG = c('galones'), iK = c('km');
  const out = [];
  for (let r = 1; r < v.length; r++) {
    const row = v[r];
    if (String(row[iV]).trim() !== VEHICULO || String(row[iT]).trim() !== 'Combustible') continue;
    const gal = num_(row[iG]);
    if (!(gal > 0)) continue;
    const t = fecha_(row[iF]);
    if (!t) continue;
    out.push({ t: t, gal: gal, rd: num_(row[iM]), km: num_(row[iK]) });
  }
  out.sort(function (a, b) { return a.t - b.t; });
  return out.slice(-n);
}

/** Último cambio de aceite de la Frontier: fecha, km en que se hizo y km del próximo (columna Vencimiento). */
function aceite_() {
  const it = DriveApp.getFilesByName(HOJA);
  if (!it.hasNext()) return null;
  const v = SpreadsheetApp.open(it.next()).getSheetByName('Historial').getDataRange().getValues();
  const h = v[0].map(function (x) { return String(x).trim().toLowerCase(); });
  const iF = h.indexOf('fecha'), iV = h.indexOf('vehículo'), iT = h.indexOf('tipo'), iK = h.indexOf('km'), iX = h.indexOf('vencimiento');
  let best = null;
  for (let r = 1; r < v.length; r++) {
    const row = v[r];
    if (String(row[iV]).trim() !== VEHICULO || String(row[iT]).trim() !== 'Cambio de Aceite') continue;
    const t = fecha_(row[iF]), prox = num_(row[iX]);
    if (!t || !(prox > 0)) continue;
    if (!best || t > best.t) best = { t: t, km: num_(row[iK]), proximo: prox };
  }
  return best;
}

function num_(x) {
  if (typeof x === 'number') return x;
  const s = String(x).replace(/[^0-9.\-]/g, '');
  return s ? parseFloat(s) : 0;
}

/** Acepta fecha de Sheets o texto "d/m/aaaa h:mm:ss". Devuelve milisegundos. */
function fecha_(x) {
  if (x instanceof Date) return x.getTime();
  const m = String(x).match(/(\d{1,2})\/(\d{1,2})\/(\d{4})\s+(\d{1,2}):(\d{2})(?::(\d{2}))?/);
  if (!m) return 0;
  return new Date(+m[3], +m[2] - 1, +m[1], +m[4], +m[5], +(m[6] || 0)).getTime();
}

/** Para probar desde el editor: ▶ Ejecutar y mira el registro. */
function probarLlenados() {
  Logger.log(JSON.stringify(llenados_(10), null, 1));
  Logger.log('Aceite: ' + JSON.stringify(aceite_()));
}

/**
 * Ordena lo que ya está suelto en "Mi unidad": mueve los navara_* a la carpeta,
 * deja una sola copia de cada nombre (la más grande) y manda a la papelera los vacíos.
 */
function ordenarArchivosViejos() {
  const dir = carpeta_();
  const it = DriveApp.searchFiles("title contains 'navara_' and 'root' in parents and trashed = false");
  const porNombre = {};
  while (it.hasNext()) {
    const f = it.next();
    (porNombre[f.getName()] = porNombre[f.getName()] || []).push(f);
  }
  let movidos = 0, papelera = 0;
  Object.keys(porNombre).forEach(function (n) {
    const lista = porNombre[n].sort(function (a, b) { return b.getSize() - a.getSize(); });
    lista.forEach(function (f, i) {
      if (i > 0 || f.getSize() === 0) { f.setTrashed(true); papelera++; }
      else { f.moveTo(dir); movidos++; }
    });
  });
  Logger.log('Movidos: ' + movidos + ' · a la papelera (duplicados o vacíos): ' + papelera);
}
