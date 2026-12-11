/**
 * Navara OBD → Google Drive
 * Recibe los registros que envía la app y los guarda en la carpeta "NavaraOBD" de tu Drive.
 *
 * Instalación (una sola vez, desde la PC):
 *  1. Entra a https://script.google.com → Nuevo proyecto. Borra lo que trae y pega este archivo.
 *  2. Cambia CLAVE por la clave secreta que te di (la misma que va al final del enlace).
 *  3. Ejecuta la función ordenarArchivosViejos (botón ▶). Google pedirá permisos: acéptalos.
 *  4. Implementar → Nueva implementación → tipo "Aplicación web":
 *       Ejecutar como: Yo · Quién tiene acceso: Cualquier usuario → Implementar.
 *  5. Copia la URL que termina en /exec y agrégale ?token=CLAVE
 *     Ese enlace completo va en GitHub → Settings → Secrets and variables → Actions → DRIVE_URL.
 */
const CLAVE = 'PON_AQUI_TU_CLAVE';   // no la guardes aquí: este repo es público
const CARPETA = 'NavaraOBD';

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
  dir.createFile(nombre, e.postData ? e.postData.contents : '', tipo);
  return ContentService.createTextOutput('OK');
}

/** Para probar que el enlace funciona desde el navegador. */
function doGet() {
  return ContentService.createTextOutput('Navara OBD listo · carpeta: ' + CARPETA);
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
