# Datenschutzerklärung

Wenn diese Übersetzung und der englische Text voneinander abweichen, gilt der englische Text.

Hed Recorder, von Solvaris. Letzte Änderung: 25. Dezember 2026.

[English](../../PRIVACY.md)

**Kurz gesagt:** Wir erhalten nichts von dir. Hed hat kein Konto, keinen Server von uns, keine Werbung, keine Nutzungsanalyse und keine automatischen Absturzberichte. Aufnahmen bleiben auf deinem Handy, solange du sie nicht irgendwohin schickst.

## Was auf deinem Handy gespeichert wird

- Aufnahmen, Transkripte, Zusammenfassungen, Titel, Tags und Einstellungen, im privaten Speicher der App.
- Eine zweite Kopie jeder Aufnahme im Ordner `Recordings/Hed`, damit sie erhalten bleibt, wenn du die App entfernst. Diese Kopie enthält auch den Titel, die Tags, den Ordner, die Markierungen und Notizen, das Transkript, die Zusammenfassung und daraus erstellte Texte. Der Ton darin ist das Original und der Text vollständig, sodass auch herausgeschnittene und verborgene Stellen dort zu hören und zu lesen sind. Sie ist nicht verschlüsselt, und andere Apps, die Audiodateien lesen dürfen, können sie lesen. Du kannst sie in "Settings" verschieben oder abschalten.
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
| Eine Aufnahme oder ein Text. Mit allem darin trägt eine Aufnahme auch Namen, Ordner, Tags, Markierungen, Text und Zusammenfassung, unverschlüsselt | Eine App, die du auswählst | Wenn du auf "Share" oder "Export" tippst |
| Die Liste deiner Aufnahmen und die, die du herunterlädst, mit allem darin. Keine gesperrten Aufnahmen und keine verborgenen Stellen; herausgeschnittene Stellen sind darin | Ein Computer in deinem Netzwerk, in seinem Browser | Nur solange der Übertragungsbildschirm geöffnet ist, nachdem du den Code vom Handy eingetippt hast. Die Verbindung ist verschlüsselt |
| Text zu einer Aufnahme, niemals Ton | Eine Webadresse, die du für eine Regel genehmigt hast | Wenn eine Regel ausgeführt wird, die diese Adresse verwendet. Vor der Genehmigung siehst du ein Beispiel dessen, was gesendet wird |
| Eine Anfrage nach einer Datei | GitHub | Wenn du tippst, um ein Modell herunterzuladen |
| Eine Anfrage nach der Liste der Versionen | GitHub | Wenn du tippst, um nach einem Update zu suchen |

Bei den letzten beiden wird nichts über dich oder deine Aufnahmen gesendet. Wie jede Website sieht GitHub deine IP-Adresse. Es gilt die Datenschutzerklärung von GitHub: https://docs.github.com/site-policy/privacy-policies/github-general-privacy-statement

Eine Aufnahme mit allem darin, ob im Browser heruntergeladen oder mit "Share" gesendet, ist eine einzige Datei: der Ton mit Namen, Ordner, Tags, Markierungen und Notizen, dem Transkript, der Zusammenfassung und daraus erstellten Texten. Die Datei ist nicht verschlüsselt. Darin steht auch, wann die Aufnahme gemacht wurde (Datum, Uhrzeit und Zeitzone) und wann sie pausiert oder unterbrochen wurde. Herausgeschnittene Stellen sind auch darin, mit Ton und Wörtern, und ein gewöhnlicher Player spielt sie ab. Verborgene Stellen sind nie darin: An ihrer Stelle ertönt ein Signalton, ihre Wörter werden im Text ersetzt und ihre Markierungen weggelassen, und eine Aufnahme mit verborgenen Stellen wird ohne ihre Zusammenfassung und ohne daraus erstellte Texte übertragen. Wie die Stimmen von Personen klingen, ist nicht darin. Gesperrte Aufnahmen werden auf diesem Weg nicht gesendet.

Ein Dienst, der deine Sicherung aufbewahrt, bekommt deine Anmeldedaten für diesen Dienst und verschlüsselte Dateien, die nur dein Wiederherstellungsschlüssel öffnet. Er sieht nicht, was darin ist, aber er sieht, wie viele es sind, wie groß sie sind, wann sie ankommen, und die IP-Adresse deines Handys. Wenn du einen Ort hinzufügst oder testest, sendet Hed auch eine winzige Testdatei dorthin, in der nichts über dich steht, und löscht sie wieder. Es gilt die Datenschutzerklärung des Dienstes. Dropbox und Google Drive gibt es nur in Versionen von Hed, die damit gebaut wurden.

In "Settings" findest du eine Liste dessen, was Hed über das Netzwerk gesendet hat: an deinen Computer (auch jede Aufnahme, die ein Computer in seinem Browser herunterlädt), an die Dienste, die deine Sicherung aufbewahren, und an die Adressen von Regeln. Was du teilst oder exportierst, Testdateien, Dateien, die eine Regel oder eine Sicherung in einen Ordner schreibt, und die Liste der Aufnahmen, die der Browser anzeigt, stehen nicht darin. Android selbst kann je nach seinen eigenen Einstellungen Dinge anzeigen oder speichern, zum Beispiel Benachrichtigungen.

## Berechtigungen

- **Mikrofon:** zum Aufnehmen, für eine Prüfung von drei Sekunden vor einer Aufnahme, wenn du sie möchtest, und für die rückwirkende Aufnahme ("Look-back recording"), nur solange du sie eingeschaltet hast. Dabei bleibt das Mikrofon offen, und Hed behält höchstens die letzten fünf Minuten, und zwar nur im Arbeitsspeicher. Sie werden Teil der nächsten Aufnahme, egal ob du sie startest oder eine deiner Regeln, sonst werden sie verworfen. Hed zeigt eine Benachrichtigung an, solange es aufnimmt oder die rückwirkende Aufnahme eingeschaltet ist, außer du hast die Benachrichtigungen von Hed ausgeschaltet.
- **Benachrichtigungen:** um zu zeigen, dass eine Aufnahme läuft, und um sie zu beenden.
- **Fingerabdruck oder Code des Handys:** um zu öffnen, was du gesperrt hast. Hed sieht beides nie, sondern nur das Ja oder Nein von Android.
- **Internet und lokales Netzwerk:** nur für das, was in der Tabelle oben steht, und um Dateien anzunehmen, die du von einem Computer sendest, solange der Übertragungsbildschirm geöffnet ist.
- **Audiodateien:** nur, wenn du Aufnahmen aus einer früheren Installation zurückholen willst.
- **Kalender, Bluetooth, exakte Alarme:** nur, wenn du eine Regel anlegst, die sie braucht.
- **Netzwerkstatus:** um zu wissen, ob du im WLAN bist und ob die Verbindung getaktet ist. Eine Sicherung zu einem Dienst wartet auf eine nicht getaktete Verbindung (meist WLAN), außer du erlaubst mobile Daten; ein Modell wird von der Projektseite nur über eine nicht getaktete WLAN- oder Kabelverbindung geladen; und eine Regel kann vom WLAN abhängen. Bei der Übertragung mit einem Computer dient er außerdem dazu, die Adresse des Handys in deinem Netzwerk zu finden und anzuhalten, wenn dieses Netzwerk wegfällt oder sich ändert.
- **Start nach einem Neustart oder Update:** um eine abgebrochene Aufnahme zu speichern und die geplanten Aufgaben und deine Regeln wieder einzurichten.
- **Arbeit im Hintergrund:** um bei ausgeschaltetem Bildschirm weiter aufzunehmen, abzuspielen oder eine lange Arbeit abzuschließen, mit einer Benachrichtigung.
- **Vibration:** damit du spürst, dass eine Aufnahme begonnen oder geendet hat.

## Andere Personen in deinen Aufnahmen

Du entscheidest, was du aufnimmst und was du damit machst, und du bist dafür verantwortlich, das Recht an deinem Ort einzuhalten. Wir haben keinen Zugriff auf deine Aufnahmen. Deshalb können wir sie für niemanden öffnen, ändern oder löschen.

## Löschen

Wenn du eine Aufnahme löschst, kommt sie für mindestens 30 Tage in den Papierkorb. Du kannst sie auch sofort endgültig löschen. Wenn sie endgültig gelöscht wird, wird auch ihre Kopie in `Recordings/Hed` gelöscht. Die nächste Sicherung löscht sie an jedem Ort, für den die Sicherung eingeschaltet ist. Es gibt zwei Ausnahmen. Solange ein anderes Handy eine Sicherung verwaltet (oder es dieses Handy vor einer Neuinstallation der App war), entfernt dieses Handy dort nichts, bis du dich entscheidest, diese Sicherung von hier aus fortzusetzen. Und Ton, den ein anderes Handy mit derselben Sicherung von sich entfernt hat, wird dort erst gelöscht, wenn du das verlangst. Ein Ort, den du ausgeschaltet oder ersetzt hast, behält, was dort liegt, bis du es dort löschst. Auf deinem eigenen Computer bleibt eine gelöschte Sicherungsdatei noch weitere 30 Tage in einem Ordner namens `removed`. Auch ein Dienst kann gelöschte Dateien je nach seinen Einstellungen noch eine Weile aufbewahren. Dateien, die du geteilt oder exportiert hast oder die ein Computer heruntergeladen hat, bleiben, wo sie sind.

Du kannst den Ton einer Aufnahme vom Handy entfernen, um Platz zu schaffen, nachdem eine Sicherung außerhalb des Handys zurückgelesen wurde und übereinstimmt. Auch die zweite Kopie im Speicher des Handys selbst, die Hed zu diesem Zeitpunkt kennt, etwa die in `Recordings/Hed`, wird entfernt, und dann liegt der Ton dort, wohin du sicherst. Eine Kopie auf einer Speicherkarte, in einer anderen App oder eine, die Hed nicht mehr kennt (zum Beispiel von vor einer Neuinstallation der App), bleibt dort. Bevor der Ton entfernt wird, kommt eine kleine Datei in diese Sicherung, damit ein anderes Handy, das dieselbe Sicherung fortführt, den Ton nicht löscht. Eine solche Aufnahme bleibt im Papierkorb, bis du sie selbst löschst.

Wenn du die App entfernst, wird alles gelöscht, was in ihr gespeichert ist. Die Kopien in `Recordings/Hed` und deine Sicherungen bleiben, bis du sie löschst.

## Änderungen und Kontakt

Änderungen an dieser Erklärung sind im Verlauf dieser Datei zu sehen. Fragen: https://github.com/solvaris-studio/hed-recorder/issues. Issues sind öffentlich, schreibe deshalb keine privaten Informationen hinein.
