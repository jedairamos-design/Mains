# Phone sonar

A web page that measures distance by sound: the phone's speaker chirps, the mic
hears the echo, and the delay gives the distance.

- `index.html`: the page (audio, controls, drawing)
- `dsp.js`: signal processing (matched filter, echo detection, simulator)
- `capture-worklet.js`: passes mic samples to the page
- `dsp.test.js`: tests against simulated echoes. Run `node --test sonar/dsp.test.js`

Phones only allow the mic over **https** (or `localhost`), so serve the folder
from an https host. Opening the file directly won't work.
