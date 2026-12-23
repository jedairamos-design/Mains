# Trip meter

A phone web app that uses GPS to show how far you drive and walk each day, where you went and where you stopped. No account and no server: trips are stored in the phone's browser storage.

- **Run locally:** `python3 -m http.server` in this folder, then open `http://localhost:8000`. On a phone it must be served over HTTPS, or the browser refuses GPS.
- **Test:** `node --test core.test.mjs`
- **Release:** bump `VERSION` in `sw.js` whenever a file changes, or installed phones keep the old copy.

Limit: browsers stop GPS when the screen locks or the app is in the background. The app keeps the screen awake while recording and marks any missed stretch as a straight-line estimate. Recording with the phone locked needs a native app.
