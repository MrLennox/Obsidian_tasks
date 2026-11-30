# Obsidian Todo & Tägliche-Notizen Widgets (Android)

Eine schlanke, native Android-App mit zwei interaktiven **Homescreen-Widgets (Jetpack Glance & Material 3)** für deinen lokalen **Obsidian-Vault**:

1. **Obsidian Todos:** Zeigt alle offenen Aufgaben gegliedert nach Seite & Überschrift, mit direktem Abhaken und Quick-Add (`+`).
2. **Obsidian Tägliche Notizen:** Zeigt die Notizen aus deinem Daily-Notes-Ordner (neueste zuerst) und ermöglicht das schnelle Erstellen oder Ergänzen neuer Notizen direkt vom Homescreen.

## Funktionen

- **Gliederung umschaltbar:** *Seite & Überschrift*, *Nur Seite*, *Nur Überschrift* oder *Flache Liste*.
- **Ausschlüsse:** Bestimmte Dateien/Ordner (z. B. `Templates/`, `Archiv.md`) oder Überschriften (z. B. `Archiv`, `## Später`) lassen sich direkt in der App oder per Tipp auf das Ausblenden-Symbol exkludieren.
- **Gesamter Vault als Quelle:** Durchsucht rekursiv alle `.md`-Dateien über das Android Storage Access Framework (versteckte Ordner wie `.obsidian`, `.trash`, `.git` und Codeblöcke werden ignoriert).
- **Obsidian Tasks & Dataview Support:** Erkennt Checkboxen (`- [ ]`, `* [ ]`, `1. [ ]`), Fälligkeits-/Planungsdaten (`📅`, `⏳`, `[due:: ...]`, `(fällig:: ...)`) und Prioritäten (`🔺`, `⏫`, `🔼`, `🔽`, `⏬`, `[priority:: ...]`).
- **Tägliche Notizen Widget:** Listet Notizen aus dem konfigurierbaren Ordner (Standard: `Daily Notes`) mit frei wählbarer Anzahl an Vorschau-Zeilen pro Notiz (`0` = nur Titel bis `10` Zeilen), öffnet Notizen direkt in Obsidian und bietet über `+` einen Schnelleingabe-Dialog (Dateiname + Text → *Speichern* oder direkt *In Obsidian* öffnen).

---

## APK über GitHub Actions bauen & installieren

1. Änderungen pushen:
   ```bash
   git add .
   git commit -m "Add grouped todos, exclusions, and daily notes widget"
   git push
   ```
2. Öffne auf GitHub **Actions → Android CI & APK Build**.
3. Lade unter **Artifacts** `obsidian-todo-widget-apk` (`app-debug.apk`) herunter und installiere sie auf deinem Android-Smartphone.

## Einrichtung auf dem Smartphone

1. Öffne **Obsidian Todos** und wähle deinen lokalen Vault-Ordner aus.
2. Stelle nach Bedarf **Gliederung**, **Ausschlüsse** und den **Tägliche-Notizen-Ordner** ein.
3. Füge beide Widgets über die Buttons in der App (oder über den Startbildschirm) hinzu.
