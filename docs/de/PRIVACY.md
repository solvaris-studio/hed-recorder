# Datenschutzerklärung

Wenn diese Übersetzung und der englische Text voneinander abweichen, gilt der englische Text.

Hed Recorder, von Solvaris. Letzte Änderung: 24. Dezember 2026.

[English](../../PRIVACY.md)

**Kurz gesagt:** Wir erhalten nichts von dir. Hed hat kein Konto, keinen Server von uns, keine Werbung, keine Nutzungsanalyse und keine automatischen Absturzberichte. Aufnahmen bleiben auf deinem Handy, solange du sie nicht irgendwohin schickst.

## Was auf deinem Handy gespeichert wird

- Aufnahmen, Transkripte, Zusammenfassungen, Titel, Tags und Einstellungen, im privaten Speicher der App.
- Eine zweite Kopie jeder Aufnahme im Ordner `Recordings/Hed`, damit sie erhalten bleibt, wenn du die App entfernst. Diese Kopie enthält auch den Titel, die Tags, den Ordner, die Markierungen und Notizen, das Transkript, die Zusammenfassung und daraus erstellte Texte. Sie ist nicht verschlüsselt, und andere Apps, die Audiodateien lesen dürfen, können sie lesen. Du kannst sie in "Settings" verschieben oder abschalten.
- Aufnahmen, die du sperrst, werden auf dem Handy verschlüsselt und haben keine solche Kopie.
- Wie die Stimmen von Personen klingen, aber nur, wenn du die Sprechererkennung einschaltest. Das sind biometrische Daten. Wenn du eine Aufnahme löschst, wird auch gelöscht, was aus ihr gelernt wurde. Wenn du die Sprechererkennung ausschaltest, werden alle diese Daten vom Handy gelöscht.

## Was das Handy verlassen kann, und nur, wenn du es willst

| Was | Wohin | Wann |
|---|---|---|
| Ton und Text | Dein eigener Computer zu Hause | Nachdem du ihn durch Scannen eines Codes gekoppelt hast. Die Verbindung ist verschlüsselt |
| Eine Sicherung | Dein Computer oder ein Ordner, den du auswählst | Nachdem du sie eingeschaltet hast. Standardmäßig verschlüsselt. Wie die Stimmen von Personen klingen, ist nur enthalten, wenn du das gesondert auswählst |
| Eine verschlüsselte Sicherung | Ein Dienst, den du auswählst: Dropbox, Google Drive, Nextcloud oder ein anderer WebDAV-Server, oder S3-Speicher wie Backblaze B2, Cloudflare R2, Wasabi, Amazon S3 oder dein eigener Server | Nachdem du ihn in "Settings" hinzugefügt hast. Ohne Verschlüsselung wird nichts dorthin gesendet. Wie die Stimmen von Personen klingen, ist nur enthalten, wenn du das gesondert auswählst |
| Alles, was Hed speichert | Dein neues Handy | Wenn du für den Wechsel auf ein neues Handy die Übertragungsfunktion von Android verwendest und sie Hed mitnimmt. Hed verschlüsselt diese Übertragung nicht, aber gesperrte Aufnahmen bleiben verschlüsselt |
| Ton oder Text, nicht verschlüsselt | Ein Ordner, den du für eine Regel auswählst | Jedes Mal, wenn diese Regel ausgeführt wird, ohne dass du etwas antippst |
| Eine Aufnahme oder ein Text | Eine App, die du auswählst | Wenn du auf "Share" oder "Export" tippst |
| Text zu einer Aufnahme, niemals Ton | Eine Webadresse, die du für eine Regel genehmigt hast | Wenn eine Regel ausgeführt wird, die diese Adresse verwendet. Vor der Genehmigung siehst du ein Beispiel dessen, was gesendet wird |
| Eine Anfrage nach einer Datei | GitHub | Wenn du tippst, um ein Modell herunterzuladen |
| Eine Anfrage nach der Liste der Versionen | GitHub | Wenn du tippst, um nach einem Update zu suchen |

Bei den letzten beiden wird nichts über dich oder deine Aufnahmen gesendet. Wie jede Website sieht GitHub deine IP-Adresse. Es gilt die Datenschutzerklärung von GitHub: https://docs.github.com/site-policy/privacy-policies/github-general-privacy-statement

Ein Dienst, der deine Sicherung aufbewahrt, bekommt deine Anmeldedaten für diesen Dienst und verschlüsselte Dateien, die nur dein Wiederherstellungsschlüssel öffnet. Er sieht nicht, was darin ist, aber er sieht, wie viele es sind, wie groß sie sind, wann sie ankommen, und die IP-Adresse deines Handys. Wenn du einen Ort hinzufügst oder testest, sendet Hed auch eine winzige Testdatei dorthin, in der nichts über dich steht, und löscht sie wieder. Es gilt die Datenschutzerklärung des Dienstes. Dropbox und Google Drive gibt es nur in Versionen von Hed, die damit gebaut wurden.

In "Settings" findest du eine Liste dessen, was Hed über das Netzwerk gesendet hat: an deinen Computer, an die Dienste, die deine Sicherung aufbewahren, und an die Adressen von Regeln. Was du teilst oder exportierst, Testdateien und Dateien, die eine Regel oder eine Sicherung in einen Ordner schreibt, stehen nicht darin. Android selbst kann je nach seinen eigenen Einstellungen Dinge anzeigen oder speichern, zum Beispiel Benachrichtigungen.

## Berechtigungen

- **Mikrofon:** zum Aufnehmen, für eine Prüfung von drei Sekunden vor einer Aufnahme, wenn du sie möchtest, und für die rückwirkende Aufnahme ("Look-back recording"), nur solange du sie eingeschaltet hast. Dabei bleibt das Mikrofon offen, und Hed behält höchstens die letzten fünf Minuten, und zwar nur im Arbeitsspeicher. Sie werden Teil der nächsten Aufnahme, egal ob du sie startest oder eine deiner Regeln, sonst werden sie verworfen. Hed zeigt eine Benachrichtigung an, solange es aufnimmt oder die rückwirkende Aufnahme eingeschaltet ist, außer du hast die Benachrichtigungen von Hed ausgeschaltet.
- **Benachrichtigungen:** um zu zeigen, dass eine Aufnahme läuft, und um sie zu beenden.
- **Fingerabdruck oder Code des Handys:** um zu öffnen, was du gesperrt hast. Hed sieht beides nie, sondern nur das Ja oder Nein von Android.
- **Internet und lokales Netzwerk:** nur für das, was in der Tabelle oben steht.
- **Audiodateien:** nur, wenn du Aufnahmen aus einer früheren Installation zurückholen willst.
- **Kalender, Bluetooth, exakte Alarme:** nur, wenn du eine Regel anlegst, die sie braucht.

## Andere Personen in deinen Aufnahmen

Du entscheidest, was du aufnimmst und was du damit machst, und du bist dafür verantwortlich, das Recht an deinem Ort einzuhalten. Wir haben keinen Zugriff auf deine Aufnahmen. Deshalb können wir sie für niemanden öffnen, ändern oder löschen.

## Löschen

Wenn du eine Aufnahme löschst, kommt sie für 30 Tage in den Papierkorb. Du kannst sie auch sofort endgültig löschen. Wenn sie endgültig gelöscht wird, wird auch ihre Kopie in `Recordings/Hed` gelöscht. Die nächste Sicherung löscht sie an jedem Ort, für den die Sicherung eingeschaltet ist. Ein Ort, den du ausgeschaltet oder ersetzt hast, behält, was dort liegt, bis du es dort löschst. Auf deinem eigenen Computer bleibt eine gelöschte Sicherungsdatei noch weitere 30 Tage in einem Ordner namens `removed`. Auch ein Dienst kann gelöschte Dateien je nach seinen Einstellungen noch eine Weile aufbewahren. Dateien, die du geteilt oder exportiert hast, bleiben, wo sie sind.

Wenn du die App entfernst, wird alles gelöscht, was in ihr gespeichert ist. Die Kopien in `Recordings/Hed` und deine Sicherungen bleiben, bis du sie löschst.

## Änderungen und Kontakt

Änderungen an dieser Erklärung sind im Verlauf dieser Datei zu sehen. Fragen: https://github.com/solvaris-studio/hed-recorder/issues. Issues sind öffentlich, schreibe deshalb keine privaten Informationen hinein.
