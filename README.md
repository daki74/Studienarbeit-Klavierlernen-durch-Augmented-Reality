# AR Piano — Klavierlernen durch Augmented Reality

Eine Android-App, die ein Blatt Papier in eine spielbare Klaviatur verwandelt.
Vier QR-Codes an den Ecken des Blattes kalibrieren die virtuelle Tastatur, und
die Handverfolgung erkennt, welche Tasten die Finger drücken. Ein Übungsmodus
führt Schritt für Schritt durch Lieder, ein optionaler Rhythmus-Modus bewertet
zusätzlich das Timing jedes Anschlags.

Diese App ist im Rahmen einer Studienarbeit entstanden.

## Voraussetzungen

**Gerät**
- Android-Smartphone oder -Tablet mit **Android 7.0 (API 24)** oder neuer
- Rückkamera
- Ausreichend Licht, damit QR-Codes und Hände klar erkennbar sind

**Entwicklungsrechner**
- Android Studio (aktuelle Version)
- Android SDK mit API 36
- Ein physisches Android-Gerät (die Kamera funktioniert nicht im Emulator)

## App ausführen

1. **Projekt öffnen** — den Projektordner in Android Studio öffnen, Gradle
   synchronisiert sich automatisch.
2. **Auf dem Gerät starten** — Gerät per USB verbinden, USB-Debugging
   aktivieren und **Run** drücken. Beim ersten Start die Kamerafreigabe erteilen.
3. **QR-Codes drucken** — vier QR-Codes mit genau den Inhalten `TL`, `TR`,
   `BR` und `BL` erzeugen (der reine Text, keine URL) und an die vier Ecken
   eines A4-Blattes kleben. Zwischen den Codes Platz lassen — dort erscheint
   später die Klaviatur.
4. **Kalibrieren** — das Smartphone im Querformat halten und auf das Blatt
   richten, bis alle vier Codes erkannt sind. Die Klaviatur erscheint
   automatisch und rastet ein. Die Schaltfläche **Reset** kalibriert neu.

**Spielen** — Zeige-, Mittel-, Ring- oder kleinen Finger über eine Taste
bewegen. Die aktive Taste leuchtet, ihr Name erscheint in der Statuszeile.

**Übungsmodus** — über **Practice** ein Lied wählen. Die nächste zu spielende
Taste ist grün markiert; wird sie getroffen, erklingt der Ton und die Markierung
rückt weiter. Wahlweise mit Metronom (das Timing wird bewertet und es werden
Sterne vergeben) oder frei ohne Zeitdruck.

**Eigene Lieder** — eine beliebige Standard-MIDI-Datei (`.mid`) nach
`app/src/main/assets/songs/` legen und die App neu bauen. Der Dateiname wird
automatisch zum angezeigten Titel.

## Eigenleistung

Der gesamte Anwendungscode in `app/src/main/java/com/example/studienarbeit/`
wurde im Rahmen dieser Arbeit selbst entwickelt. Dazu gehören insbesondere:

- **Kalibrierung und Geometrie** — Erkennung der vier QR-Marker, Auswahl der
  äußeren Eckpunkte und Berechnung der Homographie zwischen Kamerabild und einem
  normierten Klaviaturraum.
- **Tastenerkennung** — Projektion der Fingerspitzen in den Klaviaturraum und
  Zuordnung zu den weißen und schwarzen Tasten.
- **Overlay-Darstellung** (`OverlayView`) — geschichtetes Zeichnen von Tasten,
  Handskelett, aktiven Tasten und Zieltasten über dem Kamerabild.
- **MIDI-Aufbereitung** (`MidiSongLoader`) — ein eigener Parser für
  Standard-MIDI-Dateien mit Extraktion der Melodielinie.
- **Übungs- und Rhythmuslogik** — schrittweise Liedführung, taktgebundene
  Bewertung mit Metronom sowie Punkte-, Combo- und Sternesystem mit dauerhafter
  Speicherung der Bestwerte.
- **Benutzeroberfläche** — spieltypisches Startmenü, Fortschrittsansicht und das
  HUD der AR-Ansicht.
- **Audio** (`NotePlayer`) — Wiedergabe über SoundPool mit einem additiven
  Synthesizer als Rückfallebene.

## Eingebundene Bibliotheken

Die folgenden Funktionen stammen aus externen Bibliotheken und sind **nicht**
Teil der Eigenleistung. Sie werden automatisch über Gradle aufgelöst (OpenCV ist
als lokales Modul eingebunden):

| Bibliothek | Zweck |
|------------|-------|
| **MediaPipe Tasks Vision** 0.10.29 (Google) | Handerkennung und Fingerpositionen (21 Landmarken je Hand) |
| **ML Kit Barcode Scanning** 17.2.0 (Google) | Erkennung der QR-Codes für die Kalibrierung |
| **OpenCV** (als Modul) | Perspektivische Transformation (Kamerabild ↔ Klaviaturraum) |
| **CameraX** 1.3.4 (AndroidX) | Kameravorschau und Einzelbildanalyse |
| **Material Components** | Schaltflächen und Dialoge der Oberfläche |

Das MediaPipe-Handmodell (`hand_landmarker.task`) liegt bereits in
`app/src/main/assets/`; ein zusätzlicher Download ist nicht nötig.
