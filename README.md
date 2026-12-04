<p align="center"><img src="assets/qbit-browser.png" width="96" alt="QBIT Browser"></p>

# QBIT Browser

Navegador de QBIT basado en Chromium (Electron), con extensiones de la Chrome Web Store y la IA de QBIT.

- **App independiente para Windows**: instalador propio, ícono propio, se actualiza sola y se puede
  elegir como navegador predeterminado (Configuración de Windows → Aplicaciones predeterminadas, o
  desde Configuración → Navegador predeterminado en QBIT Browser).
- **El mismo navegador dentro de QBIT Desktop**: QBIT lo incluye como dependencia, así que cada arreglo
  llega a los dos.
- **IA de QBIT**: la extensión QBIT viene integrada y se conecta sola al conector de QBIT Desktop
  (puerto 17614), para que el chat de QBIT pueda consultar la IA abierta en el navegador.
- **QBIT Desktop la usa sola**: si QBIT Browser está instalado, QBIT abre esta app (botón Navegador,
  accesos rápidos, HTML del Workspace) en vez de su navegador interno, y el agente de IA del chat
  maneja sus pestañas (la abre si está cerrada). La conexión es local: `app/control.cjs` escucha solo
  en 127.0.0.1 y exige la clave que guarda en `control.json`, dentro de la carpeta de datos de la app.

Descarga: [última versión](https://github.com/Gotti23b/QBIT-Browser/releases/latest).

## Estructura

| Carpeta | Qué hay |
| --- | --- |
| `src/` | El navegador (pestañas, menús, descargas, extensiones, permisos, IA, páginas internas) |
| `app/main.cjs` | La app independiente: argumentos, instancia única, actualizaciones, predeterminado |
| `app/control.cjs` | Control desde QBIT Desktop (agente del chat y consultas de IA) |
| `build/installer.nsh` | Registro en Windows como navegador (vínculos http/https y archivos .html/.pdf) |
| `assets/` | Ícono (`qbit-browser.svg`, y el `.ico`/`.png` que genera `npm run icons`) |
| `tests/` | Pruebas de punta a punta |
| `scripts/` | Copia de la extensión QBIT, íconos y revisión de sintaxis |

La extensión QBIT tiene una sola fuente: la carpeta `browser-extension` del repo
[Gotti23b/QBIT](https://github.com/Gotti23b/QBIT). `npm run extension` la copia a `extension/`.

## Desarrollo

```
npm install
npm run extension   # copia la extensión QBIT
npm start           # abre QBIT Browser
npm test            # pruebas (en Linux: xvfb-run y un usuario que no sea root)
```

## Versiones

Cada push a `main` corre las pruebas, arma el instalador y, si cambió `version` en `package.json`,
publica el Release `v<versión>`, que llega como actualización automática. Para que QBIT Desktop use
una versión nueva del navegador, se actualiza la referencia `qbit-browser` en su `package.json`.

Más detalle en [docs/funciones.md](docs/funciones.md).
