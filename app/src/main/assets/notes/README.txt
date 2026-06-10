Place one .ogg file per note in this folder.
The app will use these instead of the built-in synthesizer for any note that has a file here.
Missing files fall back to synthesis automatically — you can add files one at a time.

Required filenames (one octave, middle C = C4):

  C.ogg   — C  (261.6 Hz)
  Cs.ogg  — C# (277.2 Hz)
  D.ogg   — D  (293.7 Hz)
  Ds.ogg  — D# (311.1 Hz)
  E.ogg   — E  (329.6 Hz)
  F.ogg   — F  (349.2 Hz)
  Fs.ogg  — F# (370.0 Hz)
  G.ogg   — G  (392.0 Hz)
  Gs.ogg  — G# (415.3 Hz)
  A.ogg   — A  (440.0 Hz)
  As.ogg  — A# (466.2 Hz)
  B.ogg   — B  (493.9 Hz)

Good free sources:
  - Salamander Grand Piano (search GitHub or musical-artifacts.com) — CC BY 3.0
  - University of Iowa Electronic Music Studios — search "Iowa piano samples"
  - freesound.org — search "piano C4", filter by Creative Commons license

Convert downloaded files to .ogg with Audacity (free) or ffmpeg:
  ffmpeg -i input.wav -c:a libvorbis -q:a 6 C.ogg

Trim each sample to about 2 seconds for best responsiveness.
