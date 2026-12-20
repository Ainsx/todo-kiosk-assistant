// Minimal service worker: required for "Add to Home Screen" to behave like an app.
// No offline caching yet — keeps things simple while testing against the local server.
self.addEventListener("install", () => self.skipWaiting());
self.addEventListener("activate", () => self.clients.claim());
self.addEventListener("fetch", () => {});
