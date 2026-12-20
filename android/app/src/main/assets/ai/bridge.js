// Puente entre QBIT Browser para Android y ai-provider.js (el mismo script de la extensión QBIT).
// ai-provider.js usa window.qbitBrowserAI (como en QBIT Browser de escritorio): acá se conecta con
// la app por "qbitAndroid", un canal que Android solo habilita en las páginas de los proveedores de IA.
(() => {
  if (window.__qbitAndroidBridge) return;
  window.__qbitAndroidBridge = true;
  let handler = null;
  const queue = [];
  window.qbitBrowserAI = {
    onPrompt(fn) {
      handler = fn;
      while (queue.length) { const [message, id] = queue.shift(); handler(message, id); }
    },
    respond(result) {
      try { qbitAndroid.postMessage(JSON.stringify(result)); } catch (error) { console.error("[QBIT] No se pudo responder a la app:", error); }
    }
  };
  window.__qbitAndroidAsk = (message, id) => { if (handler) handler(message, id); else queue.push([message, id]); };
})();
