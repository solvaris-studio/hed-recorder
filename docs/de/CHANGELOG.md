[English](../../CHANGELOG.md) · [עברית](../he/CHANGELOG.md) · [العربية](../ar/CHANGELOG.md) · **Deutsch** · [Español](../es/CHANGELOG.md) · [Français](../fr/CHANGELOG.md) · [Português](../pt-BR/CHANGELOG.md) · [Русский](../ru/CHANGELOG.md)

# Änderungsprotokoll

## 0.21.0

Die dritte öffentliche Beta.

**Bewahre von Aufnahmen, die du auf keinen Fall verlieren darfst, eine weitere Kopie auf.** Hed legt selbst eine in `Recordings/Hed` an und kann eine verschlüsselte Sicherung führen.

Unten stehen alle Änderungen seit 0.20.0.

### Neu

- **Eigene Aufnahmearten.** Lege sie in den Einstellungen unter „Aufnahmearten“ an und bestimme für jede die Qualität und das Mikrofon. Regeln und intelligente Ordner können sie verwenden. Sie werden in der Einstellungsdatei und in der Sicherung aufbewahrt.
- Eine eigene Art lässt sich umbenennen. Regeln und intelligente Ordner, die sie verwenden, folgen dem neuen Namen; früher gemachte Aufnahmen behalten den alten. Eine Art lässt sich auch löschen, und ihre Aufnahmen behalten den Namen.
- **Wähle, welche Arten der Aufnahmebildschirm zeigt.** Jede Art hat einen Schalter, und mindestens eine bleibt immer sichtbar.
- **Eine versehentlich gestartete Aufnahme abbrechen:** mit einer Papierkorb-Taste auf dem Aufnahmebildschirm, die vorher nachfragt, und mit der Taste „Abbrechen“ in der Benachrichtigung während der ersten 30 Sekunden (danach steht an derselben Stelle „Marker“). „Abbrechen“ in der Benachrichtigung fragt nicht nach.
- Eine abgebrochene Aufnahme kommt für 30 Tage in den Papierkorb. Außerhalb der App wird keine Kopie davon angelegt, und Regeln wirken nicht auf sie.
- Wenn du nach dem Abbrechen zur App zurückkehrst, sagt das eine Leiste und bietet an, die Aufnahme wiederherzustellen.

### Geändert

- **Die Übertragung mit einem Computer** ist aus dem Menü der Aufnahmeliste in die Einstellungen gewandert, unter „Sicherung und Wiederherstellung“. „Zurück“ führt dorthin zurück.
- Kürzere Namen in den Einstellungen, zum Beispiel „Transkription“ statt „Transkription und Zusammenfassung“ und „Computerübertragung“ statt „Mit einem Computer übertragen“.
- Die meisten Erklärungszeilen wurden aus den Zeilen in den Einstellungen entfernt, ebenso aus der Wiederherstellungszeile der Sicherungsseite.
- Die Warnung vor einem verlorenen Schlüssel für gesperrte Aufnahmen steht jetzt in einer eigenen Zeile auf der Datenschutzseite.

### Behoben

#### Aufnehmen und Speichern

- Das Speichern einer Aufnahme wartet nicht mehr, bis die ganze Bibliothek kopiert ist.
- Ein Druck auf „Aufnehmen“ direkt nach „Stopp“ wird nicht mehr ignoriert: Die Aufnahme startet, sobald die letzte abgeschlossen ist.
- Eine fehlgeschlagene Kodierung lässt keine halbe Datei mehr zurück.

#### Regeln, Sicherung und Transkription

- Das Öffnen der App hält eine laufende Regel oder Sicherung nicht mehr an, um sie neu zu starten.
- Eine Regel, die aufnehmen wollte, während schon etwas anderes aufgenommen wurde, wird im Protokoll als „beschäftigt“ vermerkt.
- Eine Regel, die gerade bearbeitet wird, geht nach einer Sperre oder einer Aufnahme nicht verloren.
- Eine Änderung an einer Aufnahme, während eine Regel sie liest, wird nicht übersehen.
- Die Liste der Texte, die auf die Transkription warten, verliert keinen mehr, wenn zwei Aktionen sie gleichzeitig ändern.

#### Teilen, Wiederherstellen und Übertragen

- Eine an die App geteilte Datei wird nicht erneut importiert, wenn die App aus den zuletzt verwendeten Apps geöffnet wird.
- Eine Wiederherstellung nimmt die neueste Einstellungsdatei.
- Ein Upload aus dem Browser wartet, bis er an der Reihe ist, und schlägt nicht fehl.
- Ein Upload an den Computer zu Hause, der 60 Sekunden lang feststeckt, wird abgebrochen.
- Der Server auf dem Computer zu Hause sagt, warum er eine Datei ablehnt.

#### Geschwindigkeit und Berichte

- Beim Speichern der Wiedergabeposition wird nicht mehr die ganze Aufnahme neu gelesen.
- Ein Absturzbericht nennt jetzt die genaue Stelle im Code.


Android 12 oder neuer, 64-Bit-ARM. Die Version lässt sich über 0.20.0 installieren und behält deine Aufnahmen.

Bekannt, auch in 0.20.0: Geht das Handy plötzlich aus, kann eine zusätzliche Kopie in `Recordings/Hed` zurückbleiben, und das Löschen oder Sperren der Aufnahme entfernt sie nicht. Sieh danach in dem Ordner nach, wenn du etwas Privates löschst oder sperrst.

Bekannt, auch in 0.20.0: Ist ein Sicherungsort eingeschaltet und ein anderer ausgeschaltet oder entfernt, kann die Löschfrage trotzdem sagen, dass die Sicherung gelöscht wird, während die Kopie an dem anderen Ort bleibt.

Noch nicht geprüft: Die Änderungen dieser Version wurden auf einem Emulator ausprobiert, auf Hebräisch und Englisch. Auf einem echten Handy wurden nur das Update und das Öffnen der App geprüft. Nicht geprüft: die anderen Sprachen auf dem Bildschirm und die Computerübertragung an ihrem neuen Platz.

## 0.20.0

Die zweite öffentliche Beta.

**Bewahre von Aufnahmen, die du auf keinen Fall verlieren darfst, eine weitere Kopie auf.** Hed legt selbst eine in `Recordings/Hed` an und kann eine verschlüsselte Sicherung führen.

Unten stehen alle Änderungen seit 0.12.0.

### Neu

#### Mit einem Computer übertragen

- Ein neuer Bildschirm, „Mit einem Computer übertragen“, im Menü der Aufnahmeliste. Ein Browser auf einem Computer im selben Wi‑Fi- oder Kabelnetzwerk lädt Aufnahmen vom Handy herunter und sendet Dateien an das Handy. Auf dem Computer wird nichts installiert.
- Der Bildschirm zeigt die ganze Adresse, die du in den Browser eintippst.
- Die Verbindung ist verschlüsselt (HTTPS), mit einem Zertifikat, das das Handy erstellt hat, deshalb sagt der Browser, dass sie nicht privat ist. Der Bildschirm zeigt den Fingerabdruck des Zertifikats, damit du ihn vergleichen kannst, bevor du weitermachst.
- Das Zertifikat wird einmal erstellt, sein Schlüssel bleibt im sicheren Schlüsselspeicher des Handys, und es wird derselbe Port verwendet, wenn er frei ist. So bleibt die Adresse gleich, und der Browser kann sich das Handy merken.
- Ein sechsstelliger Code, den das Handy anzeigt, lässt einen Browser einmal hinein. Danach wird der Code ausgeblendet, und „Neu starten“ erscheint. Einem anderen Browser, der die Adresse öffnet, wird gesagt, dass auf dem Handy neu gestartet werden muss. Fünf falsche Codes halten die Übertragung an.
- Sie funktioniert nur über Wi‑Fi oder ein Kabelnetzwerk und nur für Geräte im selben Netzwerk. Nie über mobile Daten oder innerhalb eines VPN.
- Sie funktioniert nur, solange ihr Bildschirm offen ist. Den Bildschirm verlassen, die App wechseln, sperren, ein anderer Bildschirm darüber, das Display ausschalten oder eine Aufnahme starten hält sie an. Der Bildschirm des Handys bleibt währenddessen an.
- Sie hält auch nach zehn Minuten ohne Nutzung an oder wenn das Netzwerk wegfällt oder wechselt. Das Handy sagt, warum sie angehalten hat (kein Wi‑Fi, zehn Minuten ohne Nutzung, zu viele falsche Codes oder Start nicht möglich), und bietet an, neu zu starten.
- Der Bildschirm zeigt, ob er auf den Computer wartet, verbunden ist, sendet oder empfängt, und wie viele Aufnahmen gesendet wurden.
- Der Bildschirm sagt, dass gesperrte Aufnahmen nicht angezeigt werden, dass verborgene Stellen als Signalton gesendet werden, dass herausgeschnittene Stellen mitgehen und dass man dies nur in einem Netzwerk nutzen soll, dem man vertraut.
- Unter Android 17 fragt die App nach der Berechtigung, Geräte im lokalen Netzwerk zu erreichen.
- Die Seite auf dem Computer listet die Aufnahmen mit Namen und Details auf, ohne die gesperrten. Sie markiert die, bei denen die herausgeschnittenen Stellen in der Datei enthalten sind, und die, deren verborgene Stellen ein Signalton sind. Sie ist in der Sprache der App, wo nötig von rechts nach links.
- Du kannst eine Aufnahme herunterladen oder die ausgewählten (alle, wenn keine ausgewählt ist) als eine ZIP-Datei, `Hed.zip`, in der gleiche Namen nummeriert werden. Jede Datei trägt ihren Namen, ihre Marker, ihren Text und ihre Zusammenfassung in sich.
- Dateien sendest du an das Handy, indem du sie auswählst oder auf die Seite ziehst. Sie gehen nacheinander und warten, bis sie an der Reihe sind, während eine andere Übertragung läuft, und der Browser warnt, bevor du die Seite mittendrin verlässt.
- Dateien vom Computer werden nur hinzugefügt. Auf dem Handy wird nichts umbenannt oder entfernt.
- Zu jeder Datei sagt die Seite, was aus ihr geworden ist: hinzugefügt, schon auf dem Handy oder in seinem Papierkorb, kein Ton darin, konnte nicht gelesen werden, kein Platz, auf dem Handy angehalten oder noch nicht fertig (dann sieh auf dem Handy nach).
- Das Handy nimmt die Dateien als Hintergrundauftrag auf, also wird er auch fertig, nachdem du den Bildschirm verlassen hast. Eine Datei wird abgelehnt, wenn nicht genug Platz ist, und für eine laufende Aufnahme bleibt immer Platz frei.

#### Teilen mit allem darin

- Ein neuer Schalter im Exportfenster, „Mit allem darin“: eine Datei mit Ton, Name, Ordner, Tags, Markern, Notizen, Transkript, Zusammenfassung und den daraus erstellten Texten.
- Sie wird über das Teilen-Menü des Handys geteilt, also auch über Bluetooth. Es gibt kein Format zu wählen und kein Speichern in einen Ordner.
- Die Datei ist nicht verschlüsselt. Das Fenster sagt das und erklärt, was mit herausgeschnittenen und verborgenen Stellen geschieht.
- Stellen, die du herausgeschnitten hast, sind in der Datei enthalten, Ton und Wörter, und ein gewöhnlicher Player spielt sie ab.
- Bei verborgenen Stellen wird der Ton neu erzeugt, mit einem Signalton an ihrer Stelle, ihre Wörter werden ersetzt, ihre Marker weggelassen, und die Zusammenfassung und die geschriebenen Texte sind nicht enthalten. Eine solche Datei bekommt eine eigene Kennung, so dass sie nie für das Original gehalten wird und ein zweites Aufnehmen derselben Datei bemerkt wird.
- Gesperrte, im Papierkorb liegende und unfertige Aufnahmen sowie solche, deren Ton nicht auf dem Handy ist, verlassen es auf diesem Weg nie. Nichts wird weitergegeben, wenn eine Aufnahme gesperrt, in den Papierkorb gelegt oder bearbeitet wurde, während ihre Datei erstellt wurde.
- Nur das Aktuelle geht mit: keine Titel oder Marker, die du ersetzt oder gelöscht hast, und keine Aufgaben, die du abgelehnt hast.
- Während die Dateien erstellt werden, wird der Fortschritt angezeigt, und die Vorschau zeigt auch den herausgeschnittenen Text.
- Hed nimmt eine solche Datei mit ihren Details als neue Aufnahme auf: entsperrt, außerhalb des Papierkorbs und mit Aufgaben nur als Vorschläge. Was darin nicht gelesen werden kann, wird weggelassen.
- Nimmst du eine Hed-eigene Datei mit genau demselben Ton auf, kommt der Ton in eine Aufnahme zurück, deren Ton vom Handy entfernt wurde, und holt diese Aufnahme aus dem Papierkorb, falls sie dort liegt. Ein überwachter Ordner lässt eine im Papierkorb liegende dort, wo sie ist, und führt keine Regeln für Ton aus, den er zurückgebracht hat.
- Ist der Ton der vorhandenen Aufnahme nicht auf dem Handy und die Datei enthält unter derselben Kennung anderen Ton, kommt die Datei als separate Aufnahme herein, außer die vorhandene ist gesperrt. Solange der Ton noch auf dem Handy ist, wird eine solche Datei als schon vorhanden gemeldet.

#### Speicher freigeben

- Eine neue Seite, die vom Bildschirm „Speicher“ aus geöffnet wird, entfernt vom Handy den Ton der Aufnahmen, die du auswählst. Name, Transkript, Zusammenfassung, Notizen und Marker bleiben.
- Sie bietet nur Aufnahmen an, die außerhalb des Handys gesichert sind: auf einem Computer zu Hause, einem Server oder einem Cloud-Dienst. Ein Ordner zählt nicht. Die größten kommen zuerst, jede mit dem Ort ihrer Sicherung, mit „Alle auswählen“ und einer Taste, die zeigt, wie viel frei wird.
- Sie sagt, warum nichts entfernt werden kann und wie viele Aufnahmen sich seit der letzten Sicherung geändert haben, und bietet „Jetzt sichern“ an.
- Vor dem Entfernen sagt sie, dass die einzige Kopie in der Sicherung liegen wird, wie viel zur Prüfung heruntergeladen wird, dass du den Wiederherstellungsschlüssel aufbewahren sollst und wie viele der ausgewählten Aufnahmen kein Transkript haben.
- Jede Beschreibung und jeder Teil des Tons wird aus der Sicherung zurückgelesen, und die Fingerabdrücke werden verglichen. Ton wird nur entfernt, wenn sich die Aufnahme seitdem nicht geändert hat, nicht gesperrt ist und nicht im Papierkorb liegt.
- Die zweite Kopie auf dem Handy wird mit entfernt, auch eine ältere, die in einem anderen Ordner geblieben ist, und eine, die über Downloads gespeichert wurde. Sie sagt, wenn noch Kopien außerhalb der App auf dem Handy sind, Android bittet dich, die zu entfernen, die nur du entfernen kannst, und eine Kopie, deren Adresse nicht gelesen werden kann, wird gemeldet.
- Entfernen und Zurückholen sind Aufträge, die abgebrochen werden können. Jeder endet mit einer Meldung, zum Beispiel wie viele Aufnahmen entfernt und wie viel freigegeben wurde.
- Eine Aufnahme, die nicht entfernt wurde, wird mit dem Grund aufgelistet: seit der Sicherung geändert, keine Antwort, die Kopie stimmt nicht überein, ein anderes Handy verwaltet die Sicherung, wartet auf Wi‑Fi, beschädigte Datei, die Dateien ließen sich nicht ändern oder gesperrt, im Papierkorb oder wird gerade transkribiert.
- Der Ton kommt von derselben Seite, über die Taste in der Liste oder aus dem Player zurück, mit einer klaren Meldung, wenn er nicht gefunden wird, die Sicherung nicht antwortet, Wi‑Fi nötig ist oder der Platz knapp ist. Er wird nur angenommen, wenn es Byte für Byte dieselbe Datei ist, und wird zuerst daneben geschrieben, bevor er an seinen Platz kommt.
- In der Liste ist eine solche Aufnahme mit „Ton nur in der Sicherung“ markiert, und ihre Abspieltaste wird zu „Ton zurückholen“. Beim Öffnen erscheint ein Feld statt der Wellenform, der Bedienelemente und der Bearbeitung. Transkript, Notizen und Marker bleiben.
- Exportieren, Teilen, Teilen der Aufnahme in zwei, Als neu speichern, Zusammenfügen, Lautstärke angleichen, Zitieren und Transkribieren bitten darum, zuerst den Ton zurückzuholen. Auch sperren lässt sie sich vorher nicht.
- Die automatische Transkription und die Transkription einer Auswahl überspringen solche Aufnahmen (eine Auswahl sagt, wie viele). Regeln, die den Ton brauchen, überspringen sie und schreiben den Grund ins Protokoll.
- Im Papierkorb wird eine solche Aufnahme nie automatisch nach 30 Tagen gelöscht, und die 30 Tage beginnen neu, wenn der Ton zurückkommt. Beim Verschieben in den Papierkorb wird das erklärt, ihre Zeile im Papierkorb sagt, dass sie bleibt, und die Frage vor dem endgültigen Löschen ergänzt, dass Ton, der nur in der Sicherung existiert, auch dort gelöscht wird und nichts davon übrig bleibt. Das Leeren des Papierkorbs vom Bildschirm „Speicher“ aus fragt dasselbe.
- Die Details der Aufnahme sagen, wann der Ton entfernt wurde, wo er gesichert war und dass er nicht geprüft werden kann, solange er nicht auf dem Handy ist.
- Eine Sicherung sendet, ersetzt oder löscht den gespeicherten Ton einer solchen Aufnahme nie. Sie hält weiterhin ihre Beschreibung aktuell und wird als diejenige markiert, die die einzige Kopie hält.
- Jeder Sicherungsort sagt, wenn entfernter Ton dort nicht mehr gefunden wird (und bittet um Aufmerksamkeit), wie viele Aufnahmen nicht an ihn gesendet wurden, weil ihr Ton nicht auf dem Handy ist, und wie viele, die du hier gelöscht hast, noch für ein anderes Handy aufbewahrt werden, mit „Auch aus dieser Sicherung löschen“. Dieses Ja gilt nur für die Aufnahmen, nach denen du gefragt wurdest.
- Eine Wiederherstellung legt nur den Ton in Aufnahmen zurück, die ohne ihn auf dem Handy sind, und ändert sonst nichts an ihnen.
- Bevor ein Sicherungsort oder die Sicherung ausgeschaltet, der Computer getrennt oder ein anderer gekoppelt oder eine neue oder verschlüsselte Sicherung begonnen wird, sagt die App, von wie vielen Aufnahmen der Ton nur dort existiert.
- Eine neue Sicherung, eine Verschlüsselung oder ein neuer Schlüssel werden zurückgehalten, solange entfernter Ton nur in der aktuellen Sicherung liegt. „Trotzdem starten“ fragt ein zweites Mal. Der Schlüssel der früheren Sicherung bleibt erhalten, so dass der Ton weiterhin daraus zurückkommen kann, und beim Löschen einer solchen Aufnahme wird gesagt, dass sie dort nicht gelöscht wird.
- Ein Handy, das eine Sicherung übernimmt, löscht keinen Ton, den das andere Handy bei sich entfernt hat.
- Wenn zwei Handys eine Sicherung nutzen, aktualisiere zuerst beide: 0.12.0 weiß nicht, dass das andere Handy den Ton entfernt hat, und kann ihn trotzdem aus der Sicherung löschen.

#### Intelligente Ordner

- Ein intelligenter Ordner ist eine gespeicherte Suche, deren Inhalt sich selbst aktualisiert. Intelligente Ordner werden auf der Seite „Ordner und Tags“ angelegt, umbenannt, geändert und gelöscht. Beim Löschen wird nur die Suche entfernt.
- Bedingungen: Wörter (jedes muss im Namen, in der Aufnahmeart, im Ordner, in den Tags, im Datum, in der Zusammenfassung oder im Transkript vorkommen), Tags, die alle vorhanden sein müssen, eine von mehreren Aufnahmearten (auch importierte und bearbeitete), ein Ordner, nur Favoriten, ein Datum (beliebig, die letzten 7, 30 oder 365 Tage oder zwischen zwei Daten) und die kürzeste und längste Dauer in Minuten.
- Er wird nicht ohne Namen und mindestens eine Bedingung gespeichert, nicht mit einem schon verwendeten Namen und nicht mit einem verkehrt herum angegebenen Längen- oder Datumsbereich.
- Die Seite zeigt, wie viele Aufnahmen jeder findet und ihre Gesamtlänge. Jeder ist außerdem eine Taste über der Aufnahmeliste, die sich mit den anderen Filtern kombiniert, und ein Tippen darauf auf der Seite öffnet die danach gefilterte Liste. Die Suche nach Bedeutung bleibt darin.
- „Die letzten so und so viele Tage“ wandert mit dem Datum mit. Gesperrte Aufnahmen und der Papierkorb erscheinen nie.
- Das Umbenennen eines Ordners oder Tags aktualisiert die intelligenten Ordner, die danach suchen (Rückgängigmachen stellt sie wieder her), und beim Entfernen wird gewarnt, welche intelligenten Ordner nichts mehr finden werden.
- Sie gehören zur Sicherung und zur Einstellungsdatei und kommen aus beiden zurück. Einer, der nicht gelesen werden kann, wird übersprungen.

#### Sprachen

- Die Bildschirme gibt es jetzt auch auf Spanisch, Arabisch, Russisch, Französisch, Deutsch und brasilianischem Portugiesisch, insgesamt acht Sprachen. Die Transkription ist weiterhin für Hebräisch.
- In den Spracheinstellungen pro App von Android kann eine Sprache nur für Hed gewählt werden.
- Tags in einer Regel können auch mit einem arabischen Komma getrennt werden.

#### Außerdem neu

- Jede der Tasten für Marker, Notiz, Name, Live-Text und Mikrofon auf dem Aufnahmebildschirm kann in den Einstellungen ausgeblendet werden. Pause und Stopp bleiben immer, und eine ausgeblendete Marker-Taste lässt ihren Platz leer, damit sie sich nicht verschieben. Die Wahl gehört zur Einstellungsdatei und zur Sicherung.
- Ein neuer Hinweis, „Keine Aufnahme über Bluetooth“, sagt, wenn das gewählte Bluetooth-Mikrofon nicht verwendet wird, während die App es weiter versucht.
- Transkripte, Zusammenfassungen und andere Texte, um die du gebeten hast, werden jetzt in einer Warteschlange gespeichert. Sie gehen nicht mehr verloren, wenn die App geschlossen wird oder das Handy neu startet: Sie werden fortgesetzt, wenn die App geöffnet wird, und auch, während das Handy mit genügend Akku lädt.
- Eine Anfrage, die der Computer zu Hause nicht annehmen konnte, weil er nicht erreichbar, beschäftigt, voll oder fehlerhaft war, wird aufbewahrt und später erneut gestellt. Eine, die er versucht hat und nicht erledigen konnte, wird dreimal gesendet und dann als fehlgeschlagen markiert. Eine, die dreimal gestartet wurde, ohne dass etwas geschah, wartet auf „Erneut versuchen“.
- Wenn die tägliche Zeit von Android für lange Aufgaben aufgebraucht ist, wird das Fertige behalten, der Rest wird nicht abgebrochen und geht weiter, wenn die App geöffnet wird, und eine Meldung sagt das. „Erneut versuchen“ auf einer Benachrichtigung behält die Anfrage, bis die App geöffnet wird, wenn Android keine Arbeit starten lässt.
- Eine geteilte Sprachnachricht, die in „Transkribieren ohne Speichern“ geöffnet wird, kommt an den Anfang der Warteschlange.
- Mit einem Screenreader bietet die Suchleiste des Players das Springen um die gewählte Anzahl von Sekunden und zum vorherigen oder nächsten Marker oder Stopp an (mit seiner Zeit genannt), und in den Bearbeitungswerkzeugen auch Schritte von einer Sekunde und einer Zehntelsekunde.
- Ein Screenreader liest den Übertragungscode Ziffer für Ziffer vor.

### Geändert

- Die Warnung über eine Aufnahme, die noch gespeichert werden muss, bittet bei vollem Speicher darum, Platz zu schaffen, und hat eine Taste, die den Speicher des Handys öffnet.
- Die Erklärung der Marker-Taste am Headset sagt, dass das Headset sie bei einem Bluetooth-Mikrofon als Anruftaste behandeln kann, und dann wird kein Marker gesetzt.
- Die App hält 8 MB in Reserve, so dass das Verschieben in den Papierkorb, das Löschen und das Aktualisieren der Liste auch auf einem vollen Handy funktionieren.
- Nach dem Löschen sagt die App, wenn möglicherweise eine Kopie der Aufnahme außerhalb von ihr zurückbleibt.
- Das Leeren des Papierkorbs vom Bildschirm „Speicher“ aus stellt dieselbe Frage wie das Löschen aus dem Papierkorb, mit der Größe.
- Die Texte zum Übernehmen einer Sicherung, zum Starten einer separaten und zum Verschlüsseln sagen genauer, was erneut gesendet wird und was nur in der alten Sicherung bleibt, und dass eine alte, unverschlüsselte Sicherung so bleibt.
- Die Meldung über einen verlorenen Wiederherstellungsschlüssel sagt, dass du zuerst den Ton, der nur in der Sicherung ist, mit dem aufgeschriebenen Schlüssel zurückholen sollst.
- Die Seite zur Spracherkennung sagt, dass die Transkription für Hebräisch gemacht ist.
- Im Sprecherfenster sieht und liest sich das Verschieben eines Absatzes zu einem anderen Sprecher wie eine Aktion, mit einem Pfeil, und nicht wie etwas zum Ankreuzen.
- Das Löschen einer Regel vergisst auch, welche Dateien ihres überwachten Ordners sie gesehen oder probiert hatte.
- Der noch nicht abgespielte Teil der Schallwelle ist besser zu sehen, auch in der Suchleiste, und eine stille Stelle auf der Aufnahmewelle hat eine Linie darunter, damit sie nicht nur von der Farbe abhängt.

### Behoben

#### Aufnehmen und Speichern

- Das Beenden eines Speichervorgangs, das Ein- oder Ausschalten des Mithörens oder ein fehlgeschlagener Start nimmt einem anderen noch laufenden Speichervorgang nicht mehr den Schutz (die Benachrichtigung und das Wachhalten des Prozessors).
- Ein Speichervorgang läuft bis zum Ende, auch wenn Android den Aufnahmedienst schließt.
- Eine vom Widget oder von der Kachel gestartete Aufnahme, genau als ein Speichervorgang endete, wird nicht mehr durch dessen Aufräumen gestoppt, und ein Start direkt nach dem Stoppen kollidiert nicht mehr mit dem Stopp.
- Eine Aufnahme, die nicht in eine Datei umgewandelt werden konnte, fehlt nicht mehr stillschweigend. Die Reiter für Aufnehmen und Liste zeigen, wie viele noch gespeichert werden müssen, mit einem Tippen zum erneuten Versuch, und eine Benachrichtigung sagt es.
- Ein Speichervorgang, der mangels Platz fehlschlug, wird erneut versucht, nachdem Platz geschaffen wurde.
- Die App sagt nicht mehr, dass alles gespeichert wurde, während ein Speichervorgang wartet oder fehlgeschlagen ist. Sie sagt nur dann, dass eine unterbrochene Aufnahme gespeichert wurde, wenn das wirklich so ist, und nimmt eine frühere Meldung „bis hierher gespeichert“ zurück, wenn das Speichern fehlschlägt.
- Ein Druck auf „Aufnehmen“ bei völlig vollem Speicher sagt, dass kein Platz ist, statt den Rekorder abstürzen zu lassen, und eine Aufnahme, die nicht starten kann, hinterlässt keinen leeren Ordner.
- Ein unerwarteter Fehler beim Abschließen einer Aufnahme beendet nicht mehr den Rekorder, was eine laufende Aufnahme mitreißen konnte, und tut das auch nicht mehr bei jedem Start der App erneut.
- Die rohen Tonstücke werden erst gelöscht, nachdem die Details der fertigen Aufnahme gelesen wurden.
- Der Hintergrundauftrag, der unfertige Aufnahmen rettet, wartet nicht mehr ewig, wenn eine davon nicht gespeichert werden kann.
- Ein kleiner Schreibvorgang, der auf voller Platte fehlschlägt, lässt seine temporäre Datei nicht mehr zurück.
- Eine Aufnahme oder ein Mithören, um das gebeten wurde, bevor das Mikrofon erlaubt war, startet auch dann, wenn der Bildschirm inzwischen neu aufgebaut wurde, zum Beispiel durch Drehen des Handys.
- Bei großer Bibliothek wartet ein Druck auf „Aufnehmen“ nicht mehr auf die Prüfung auf unfertige Aufnahmen.
- Der Hinweis „nichts zu hören“ erscheint nicht mehr sofort, wenn ein langer Anruf endet.
- Eine pausierte Aufnahme lässt das Handy schlafen, außer sie hat eine Stoppzeit, statt den Akku leer zu ziehen.
- Ein minimierter Aufnahmebildschirm bleibt minimiert, wenn das Handy gedreht wird.

#### Mikrofon und Bluetooth

- Die Wahl eines Bluetooth-Mikrofons öffnet jetzt die Bluetooth-Sprachverbindung, so dass der Ton von ihm kommt und nicht vom eigenen Mikrofon des Handys.
- Ein gewähltes Mikrofon, das die Verbindung verliert und zurückkommt oder von einem Anruf belegt wird, wird erneut angefordert.
- Regeln, die mit einem Bluetooth-Gerät beginnen, funktionierten auf einem echten Handy nicht, weil die App die Ereignisse zum Verbinden und Trennen nicht empfing. Jetzt tut sie es, und ein Gerät mit zwei Verbindungsarten zählt einmal.

#### Ein volles Handy

- Verschieben in den Papierkorb, endgültiges Löschen, Umbenennen, als Favorit markieren und Marker bearbeiten sagen auf einem vollen Handy, dass kein Platz ist, statt abzustürzen.
- Das Öffnen der App bei vollem oder beschädigtem Speicher lässt sie nicht mehr abstürzen, während sie alten Papierkorbinhalt aufräumt. Eine Liste, die nicht gelesen werden konnte, zeigt, dass der Speicher voll ist, statt leer auszusehen, und die Liste und andere Live-Ansichten versuchen es erneut.
- Die Wiedergabe lässt die App nicht mehr abstürzen, wenn die Hörposition nicht gespeichert werden kann.
- Das Speichern einer Regel, einer Einstellung, des Dateinamenmusters oder einer Tonwahl sowie das Hinzufügen oder Entfernen eines Wörterbuchworts sagen, dass kein Platz ist, und lassen die Seite offen, statt abzustürzen. Die Regelseite schließt sich erst, wenn die Regel geschrieben ist.
- Die Korrektur eines Wortes wird behalten, auch wenn das Wörterbuch es nicht lernen kann.
- Wenn mehrere Aufnahmen zusammen in den Papierkorb gelegt, gesperrt oder gelöscht werden, hält eine fehlgeschlagene die anderen nicht mehr auf. Ein fehlgeschlagenes Schreiben beim Sperren lässt nicht mehr andere Aufnahmen ungesperrt oder ihre Namen in Benachrichtigungen stehen.
- Eine Aufnahme vom Widget oder von der Kachel wird nicht mehr mangels Platz abgelehnt wegen dessen, was ein unterbrochener Import, eine Transkription oder eine Modellübertragung zurückgelassen hat: Das wird zuerst aufgeräumt. Aufgeräumt wird auch, wenn ein Speichervorgang keinen Platz findet.

#### Arbeitsdateien und lange Aufgaben

- Die Arbeitsdateien für Wiederherstellen, Bearbeiten, Zusammenfügen, Importieren, schnelle Transkription, Transkription auf dem Handy und das Senden von Ton an den Computer zu Hause liegen nicht mehr in dem Cache, den Android leert, wenn der Platz knapp wird. So kann eine Aufnahme nicht mehr mit fehlendem Teil ihres Tons herauskommen, und eine Wiederherstellung kann keinen Erfolg mehr für eine melden, die ihren Ton verloren hat.
- Das Starten einer weiteren langen Aufgabe löscht nicht mehr den Ordner, in den ein laufender Import oder ein Import durch eine Regel noch schreibt.
- Die Benachrichtigung „wird bearbeitet“ bleibt nach dem Ende der Arbeit nicht mehr hängen, mit einer Taste „Abbrechen“, die sie nicht entfernt.
- Eine zweite lange Aufgabe kann nicht mehr neben der ersten laufen und deren Fortschrittsbalken und Taste „Abbrechen“ mitbenutzen.
- Transkriptionen, die das Handy selbst für die Ladezeit eingereiht hat, verbrauchen nach dem Abstecken nicht mehr den Akku.
- Wenn die tägliche Zeit von Android für lange Aufgaben aufgebraucht ist, stoppt der Dienst sich selbst, so dass Android die App nicht mehr beendet, weil sie ihn laufen lässt, und die Fortschrittsbenachrichtigung kommt nicht zurück.

#### Papierkorb, Löschen und Kopien

- Eine vorspringende Uhr des Handys leert den Papierkorb nicht mehr auf einmal. Eine Aufnahme wird erst gelöscht, nachdem sie zweimal im Abstand von drei Tagen als abgelaufen erkannt wurde, sie bleibt also etwa drei Tage länger.
- Beim endgültigen Löschen einer einzelnen Aufnahme ist die Frage für eine einzelne formuliert.
- Die Fragen zum Papierkorb und zum Löschen versprechen nicht mehr, dass eine Sicherung gelöscht wird, wenn sie behalten wird, weil ein anderes Handy sie verwaltet. Ist keine Sicherung eingeschaltet, sagen sie nicht, dass eine Sicherung gelöscht wird, und warnen, dass erneutes Einschalten derselben Sicherung diese Aufnahmen daraus löschen kann.
- „Jede Aufnahme hat eine Kopie“ wird nur angezeigt, wenn es stimmt, wobei gesperrte Aufnahmen ohne Kopie mitgezählt werden.

#### Bearbeiten und Marker

- Schnelles Hinzufügen, Löschen oder Bearbeiten von Markern, oder bevor sie geladen waren, löscht nicht mehr andere Marker und ihre Notizen.
- Mehrere Schnitte, Verbergungen oder Rückgängigschritte nacheinander werden alle behalten.
- Teilen, Als neu speichern und Zusammenfügen verwenden die Bearbeitungen so, wie sie geschrieben sind, und sagen, dass sie fehlgeschlagen sind, wenn diese nicht gelesen werden können, statt eine Aufnahme ohne die Schnitte oder verborgenen Stellen zu erzeugen.

#### Sicherung und Wiederherstellung

- Die automatische Sicherung und das Transkribieren beim Laden funktionieren nach einem Neustart des Handys oder einem App-Update weiter, ohne dass die App geöffnet wird.
- Eine vom Widget oder von der Kachel ohne Öffnen der App gemachte Aufnahme wird bald danach gesichert.
- Eine Wiederherstellung, die das Transkribieren beim Laden einschaltet, plant es sofort ein.
- Das Anhören einer Aufnahme markiert sie nicht mehr als geändert, so dass sie deswegen nicht erneut gesichert oder kopiert wird.
- Das Wiederherstellen einer Sicherung auf einem Handy, das schon eigene Aufnahmen hat, ändert nicht mehr die gewählte Aufnahmeart.
- Eine Wiederherstellung, der der Platz ausgeht, lässt das Handy mit derselben Sicherung weiterarbeiten, so dass neue Aufnahmen nicht ohne Sicherung bleiben, und sagt das.
- Die Erklärung zum Computer einer anderen Person erscheint im Verschlüsselungsfenster nur, wenn ein solcher Ort Verschlüsselung verlangt hat.
- Ein geändertes Zertifikat des Computers zu Hause wird an seinem Sicherungsort angezeigt, mit einer Taste zum erneuten Verbinden. Eine fehlende Berechtigung für das Heimnetzwerk wird nicht mehr so gemeldet, als wäre der Computer nicht erreichbar.

#### Transkription und Modelle

- Das Abbrechen einer Transkription lässt nicht mehr alle anderen wartenden fehlschlagen.
- Eine Transkription, deren temporäre Tondatei verschwindet, läuft nicht mehr endlos im Kreis. Sie schlägt fehl und kann erneut versucht werden.
- Abbrechen wirkt auch während langer Abschnitte, in denen niemand spricht.
- Ein Tonstück, das nicht gelesen werden kann, wird nicht mehr als Stille behandelt, wobei seine Wörter im Transkript fehlten.
- Eine sehr lange Transkription gibt erst auf, wenn die Engine dreimal ohne Fortschritt dazwischen abstürzt, nicht nach dreimal insgesamt.
- Eine erneute Bitte um einen Text, während er nach „Abbrechen“ noch anhält, wird nicht mehr ignoriert, und ein Abbrechen genau beim Ende einer Transkription lässt deren automatische Zusammenfassung nicht mehr laufen.
- Aufnahmen, die darauf warten, dass du ein Modell wählst, werden auch dann transkribiert, wenn der Bildschirm inzwischen neu aufgebaut wurde.
- Eine halb heruntergeladene oder leere Modelldatei tritt nicht mehr an die Stelle des funktionierenden Modells, und eine gute Datei wird nicht abgelehnt, weil ihr erstes Stück sehr klein ankommt.
- Das Download-Fenster und die Benachrichtigung nennen das Modell, das geholt wird (Live-Text, Suche nach Bedeutung oder eine Datei), nicht immer das Sprachmodell.
- Das Fenster für eine geteilte Sprachnachricht sagt, dass die Transkription angehalten wurde (auch nach „Abbrechen“ in der Benachrichtigung), und bietet an, es erneut zu versuchen, statt eines endlosen Fortschrittsbalkens. Wenn Android die App beendet hat und das Fenster zurückkommt, liest es die Nachricht erneut.

#### Der Computer zu Hause

- Ein Computer, der beschäftigt, voll oder fehlgeschlagen ist oder ein geändertes Zertifikat zeigt (mit dem Rat, neu zu verbinden, und einer Warnung, dass sich jemand als er ausgeben könnte), wird als solcher gemeldet und nicht als nicht erreichbar. Eine Tondatei, die auf dem Handy nicht gelesen werden kann, wird nicht mehr dem Computer angelastet.
- Koppeln mit einem veralteten Code oder ohne die Berechtigung für Geräte in der Nähe sagt, was davon falsch ist.
- Beim Holen des Sprachmodells wird gesagt, wenn der Computer das Handy nicht mehr kennt, sich sein Zertifikat geändert hat oder die Berechtigung fehlt.
- Unter Android 17 bitten die Bildschirme für Transkript, Zusammenfassung, Frage und Spracherkennung sowie eine geteilte Sprachnachricht um die Berechtigung, den Computer zu erreichen, statt einfach zu scheitern.
- Ein Sprecher ohne Namen wird an den Computer gesendet und in Zusammenfassungen in der Sprache der Anfrage geschrieben, Hebräisch oder Englisch, und nicht in der Sprache des Bildschirms.

#### Regeln und überwachte Ordner

- Eine Aufnahme oder eine Regel, die nicht gelesen werden kann, hält nicht mehr alle anderen Regeln an. Sie wird einmal im Regelprotokoll vermerkt.
- Ein fehlgeschlagener Durchlauf der Regeln wird später erneut versucht. Ein Schritt, der fehlschlägt, weil das Handy voll ist, wird erneut versucht und im Protokoll vermerkt, und eine Regel, deren Speichern auf voller Platte halb fehlschlug, kann danach nicht auf jede alte Aufnahme laufen.
- Eine Regel, die transkribiert oder zusammenfasst, wartet bis zu drei Tage auf einen Computer zu Hause, der die Arbeit nicht annehmen kann, und fragt immer seltener, statt nach wenigen schnellen Versuchen zu scheitern. Wartende Schritte werden auch nach einem Neustart des Handys wieder geprüft.
- Schritte, die die Wörter brauchen, etwa Zusammenfassen, Teilen, Exportieren des Textes oder Senden an eine Adresse, warten, bis die Wörter da sind.
- Das Regelprotokoll sagt, warum der Computer zu Hause einen Schritt nicht ausgeführt hat.
- Ein überwachter Ordner, der kurz nicht verfügbar ist oder nur einen Teil seiner Dateien zeigt, lässt nicht mehr alle als neu gelten, erneut importiert werden und die Regel nochmals laufen. Eine Datei wird nicht ein zweites Mal importiert, wenn die Regel direkt nach dem Import fehlschlägt.
- Eine überwachte Datei, die nicht übernommen werden konnte, wird mit wachsenden Abständen bis zu achtmal erneut versucht, statt als gesehen markiert zu werden. Eine, für die kein Platz war, wird importiert, sobald Platz da ist.
- Wörter in einer Regel, die für das Datum oder die Uhrzeit stehen, werden auch nach einem Wechsel der App-Sprache noch ausgefüllt.

#### Widget

- Ein während einer Aufnahme hinzugefügtes oder neu gezeichnetes Widget behält seine Tasten für Stopp, Pause und Marker, statt untätig auszusehen, und seine Uhr läuft ab der richtigen Zeit weiter, auch im Pausenzustand.
- Das Öffnen der App zeichnet das Widget neu, so dass seine Wörter einem Sprachwechsel folgen.
- Im zweizeiligen Widget stehen die Wörter unter den Symbolen und werden kleiner, um hineinzupassen, statt auf einem schmalen Widget abgeschnitten zu werden: in Ruhe „Aufnehmen“ und die drei Aufnahmearten, während der Aufnahme „Pause“, „Weiter“ und „Marker“.

#### Bildschirme, Drehen des Handys und Sprachen

- Das Drehen des Handys, ein Sprachwechsel oder das Neuaufbauen des Bildschirms durch Android behält die Auswahl (ohne inzwischen verschwundene Aufnahmen), den Suchtext (ohne dass die Tastatur aufspringt), die Filter, die Stelle in der Liste, das Angebot, eine gerade gespeicherte Aufnahme zu benennen und abzulegen, und einen aus einer Benachrichtigung geöffneten Player.
- Offene Fenster und das darin Getippte bleiben ebenfalls: eine Frage, Namen, Ordner, Tags und Sprecher, Markertext, das Springen zu einer Zeit, ausgewählte Wörter, eine Wortkorrektur mit ihren Kästchen, die Menüs für Tempo, Springen, Zusammenfassung und Schreiben, die Bestätigungen zum Speicher und die Fragen der Seite „Ordner und Tags“.
- Ein neuer Wiederherstellungsschlüssel oder Sperrcode auf dem Bildschirm wird beim Drehen des Handys nicht mehr durch einen anderen ersetzt, und dein Fortschritt in diesem Fenster bleibt.
- Ein Name, der überwiegend hebräisch ist, aber mit einem englischen Wort beginnt, läuft von rechts nach links (und bleibt auf derselben Bildschirmseite), ein Name ohne Buchstaben (ein Datum, eine Telefonnummer) läuft von links nach rechts, und die Namen der laufenden und der abgespielten Aufnahme und in der Liste des Gesendeten laufen in ihrer eigenen Richtung.
- Bei großer Schrift nehmen die Namen der Reiter und Aufnahmen zwei Zeilen ein, und die Wellenform im Player wird niedriger.
- Die Taste unter einer Problemmeldung sitzt unter dem Text, statt ihn von der Seite zusammenzudrücken.
- Der Link zur Datenschutzerklärung in den Einstellungen öffnet sie in der Sprache der App. Auf Hebräisch öffnete er die englische.
- Das Benennen eines Sprechers aktualisiert auch Zusammenfassungen und geschriebene Texte, die in einer anderen Sprache als der des Bildschirms erstellt wurden.

#### Teilen und Dateien

- Das Teilen von mehr als 200 Aufnahmen auf einmal schließt die App nicht mehr. Sie sagt, dass bis zu 200 geteilt werden können, und schlägt vor, sie in einen Ordner zu speichern, und in den Exportfenstern für Ton und Transkript ist die Taste zum Teilen ausgeschaltet, mit dem Grund darüber. Speichern geht weiterhin. Wenn Android ein Teilen verweigert, wird eine Meldung angezeigt.
- Wenn du aus Hed teilst, bietet die Liste nicht mehr an, die Datei zurück in Hed zu importieren oder mit Hed zu transkribieren.
- Eine Hed-Datei, die ein anderes Programm erstellt oder geändert hat, kann nicht mehr gesperrt, geschlossen oder schon im Papierkorb ankommen.
- Beim Aufnehmen einer M4A- oder WAV-Kopie von Hed, die außerhalb der App geändert wurde, bleibt die alte Beschreibung nicht mehr darin, was jede zweite Kopie der neuen Aufnahme ihre Prüfung nicht bestehen ließ.
- Eine MP3, die Hed erstellt und ein anderes Programm neu getaggt hat, auch im älteren Format ID3 2.3, wird erkannt, und ihre Details werden richtig gelesen.

#### Screenreader

- Die Uhr im Player liest die Zeit vor, nicht nur, dass man sie antippen kann, um zu einer Zeit zu springen. Die Tempotaste sagt das aktuelle Tempo.
- Auf dem Startbildschirm liest die Taste zurück zur Aufnahme die laufende Zeit vor, die Leiste der laufenden Aufnahme liest, was darin steht, die runden Aufnahmetasten werden als Tasten angesagt, und das Widget sagt, wenn die Aufnahme pausiert ist.
- Gleich aussehende Tasten sagen, worauf sie wirken: eine Bearbeitung rückgängig machen, einen Marker bearbeiten oder löschen (mit Text und Zeit), Rückgängig im Regelprotokoll (mit Regel und Zeit), eine Aufgabe annehmen oder ablehnen, im Papierkorb wiederherstellen oder löschen. Abspieltasten unbenannter Aufnahmen nennen Datum und Uhrzeit.
- Jeder Eintrag des Regelprotokolls wird als ein Element gelesen, seine Rückgängig-Taste getrennt davon.
- Ein neuer Wiederherstellungsschlüssel oder Sperrcode wird Zeichen für Zeichen gelesen, mit einer Pause zwischen den Gruppen.
- Aufklappbare Zeilen sagen, ob sie geöffnet sind, etwa Lizenzen, weitere Exportoptionen und Monate, und Überschriften sind als Überschriften gekennzeichnet, darunter die Aufnahmeart auf dem Aufnahmebildschirm.
- Einfachauswahlen werden als solche mit ihrem Zustand angesagt: Aufnahmearten, Sortierreihenfolge, Ordnerlisten, Exportformate für Ton und Transkripte, Mithördauern, die Tasten der Aufgabenseite und die Tasten, Geräte und Adressen des Regeleditors. Das Mikrofonmenü sagt, welches in Verwendung ist, und Wochentage werden mit ihren vollen Namen gelesen.
- Zeilen, die gedrückt werden können, werden als Tasten angesagt: Marker, Aufnahmen und ihr Sortierfenster, Ordner und Tags, Sprechernamen, Regelkarten, Speicherzeilen, geschriebene Texte und Zusammenfassungszeilen, zitierte Passagen in Antworten und die Zeile, die sagt, dass eine Aufnahme gespeichert wurde, die auch höher ist.
- Punkte der Bereitschaftsprüfung, die Aufmerksamkeit brauchen, haben ein Warnzeichen, nicht nur eine andere Farbe, und werden als Aufmerksamkeit erfordernd vorgelesen.
- Ein Transkriptabsatz sagt, wenn Wörter darin herausgeschnitten wurden, beim Teilen verborgen sind oder falsch sein können. Die Leiste der Aktionen für ausgewählte Wörter ist ein eigener Teil des Bildschirms.
- Es wird angesagt, wenn etwas von selbst erscheint: die Sicherung wird vor einer Wiederherstellung geprüft, ein falscher Schlüssel oder Code, ein Fehler beim Live-Text, der Text einer geteilten Sprachnachricht ist fertig oder es wurde keine Sprache gefunden.

### Datenschutz und Sicherheit

- Die KI-Bibliothek auf dem Gerät wurde von ONNX Runtime 1.32.0 auf 1.28.0 zurückgesetzt, so dass die App keinen Telemetriecode von Microsoft mehr enthält. In 0.12.0 war der Teil, der ihn startet, entfernt, und es wurde keine Verbindung davon gesehen.
- Die App deklariert keine neue Berechtigung. Die Netzwerkberechtigungen werden jetzt auch für die Übertragung verwendet, und die App nimmt Verbindungen nur an, solange der Übertragungsbildschirm offen ist.
- Marker innerhalb verborgener Stellen werden nicht mehr in eine Aufnahme übernommen, die durch Teilen, Zusammenfügen oder Als neu speichern entsteht.
- Eine neue Aufnahme aus einer mit verborgener Stelle wird nicht mehr nach dem Titel benannt, den die Zusammenfassung ihr gegeben hat.
- Eine verborgene Stelle, die bis zum Ende einer Aufnahme reicht, deckt auch das letzte bisschen Ton und Wörter ab.
- Die Liste des Gesendeten vermerkt ein Senden erst, nachdem der Computer als der gekoppelte geantwortet hat, und nichts, wenn die Berechtigung fehlt und nichts das Handy verlassen hat. Jede Aufnahme, die ein Computer herunterlädt, wird aufgelistet, bevor ihr erstes Byte geht.
- Die Warteschlange der Texte enthält nur Kennungen von Aufnahmen und keine Wörter, Nachrichten aus „Transkribieren ohne Speichern“ werden nie hineingeschrieben, und eine Anfrage wird verworfen, wenn ihre Aufnahme inzwischen in den Papierkorb gelegt oder gesperrt wurde.
- Die Datenschutzerklärung sagt jetzt in allen ihren Sprachen, dass die zweite Kopie in `Recordings/Hed` den ursprünglichen Ton und den ganzen Text enthält, so dass Stellen, die du geschnitten oder verborgen hast, dort weiterhin gehört und gelesen werden können.
- Sie beschreibt die Übertragung mit einem Computer und die Datei mit allem darin: nicht verschlüsselt, mit herausgeschnittenen Stellen und mit Datum, Uhrzeit, Zeitzone und Pausen, nie mit verborgenen Stellen oder Stimmdaten, und sie bleibt, wo sie gespeichert wurde, auch nachdem du die Aufnahme gelöscht hast.
- Sie beschreibt das Entfernen von Ton nach einer geprüften Sicherung: Die zweite Kopie wird mit entfernt, die Aufnahme bleibt im Papierkorb, bis du sie löschst, der Sicherung wird eine kleine Datei hinzugefügt, und Kopien, die Hed nicht mehr verfolgt, bleiben.
- Sie nennt die zwei Fälle, in denen Löschen auf dem Handy nicht aus einer Sicherung löscht: Ein anderes Handy verwaltet sie (bis du wählst, diese Sicherung von diesem Handy aus weiterzuführen), oder ein anderes Handy hat diesen Ton bei sich entfernt. Und dass der Papierkorb eine Aufnahme mindestens 30 Tage aufbewahrt.
- Sie erklärt jetzt Berechtigungen, die die App schon hatte: den Zustand des Netzwerks, den Start nach einem Neustart oder Update, das Arbeiten im Hintergrund und die Vibration.

### Unter der Haube

- Die Übertragung ist ein kleiner HTTPS-Server innerhalb der App, an der einzigen Stelle, die Netzwerkverbindungen öffnet und jetzt auch als einzige lauscht. Er lauscht auf Port 8765 oder einem zufälligen, begrenzt, wie viele Verbindungen offen sind, wie groß und langsam eine Anfrage sein darf und wie lange sich nichts bewegen darf, und sendet strenge Sicherheitsheader für Browser und eine Content Security Policy. Downloads sind einfache Links, die sich in einem neuen Tab öffnen.
- Namen eingehender Dateien werden bereinigt, und es läuft immer nur eine Datenübertragung.
- Eine Beschreibung in einer eingehenden Datei, die länger als 32 MiB oder als die Datei selbst ist, wird abgelehnt, Titel werden auf 200 Zeichen gekürzt und von Steuerzeichen befreit, eine unlesbare Beschreibung eines anderen Programms wird entfernt, und halb empfangene Dateien werden aufgeräumt.
- Der Rekorder ändert seinen Zustand nur auf einem Thread, was Wettläufe zwischen Speichern, Starten und Stoppen schließt. Ein Speichervorgang, der den Dienst überlebt, wird als laufendes Speichern angezeigt und nicht ein zweites Mal aufgegriffen.
- Bluetooth-Ereignisse haben ihren eigenen Empfänger, wartende Texte haben ihren eigenen Auftrag für die Ladezeit, und Reste werden beim Start der App aufgeräumt.
- Die Bibliotheksdatenbank ging von Version 6 auf 7. Eine Aufnahme ohne ihren Ton ist in `away.json` vermerkt, mit Fingerabdruck, Größe und Sicherungsorten des Tons, und es wird keine zweite Kopie mehr für sie angelegt. Intelligente Ordner werden in `smart.json` aufbewahrt, wobei eine beschädigte Datei beiseitegelegt und nicht überschrieben wird und unbekannte Felder erhalten bleiben.
- Die Hinweise zu Drittanbietern entsprechen dem Inhalt von ONNX Runtime 1.28.0.
- Release-Builds kommen von Build zu Build gleich heraus, als Vorbereitung für F-Droid. Der Release-Build wird verkleinert, aber nicht mehr optimiert, und das App-Bundle wird nicht nach Sprache aufgeteilt.
- Die Codemodule sind in die Ordner `core/` und `features/` gruppiert, mit denselben Namen.

### Der Server auf dem Computer zu Hause

- Nachdem er geantwortet hat, dass er beschäftigt ist oder keinen Platz hat, nimmt der Server den Rest des Uploads entgegen, so dass das Handy die Antwort erhält statt einer abgebrochenen Verbindung.


Android 12 oder neuer, 64-Bit-ARM. Die Version lässt sich über 0.12.0 installieren und behält deine Aufnahmen.

Bekannt, auch in 0.12.0: Geht das Handy plötzlich aus, kann eine zusätzliche Kopie in `Recordings/Hed` zurückbleiben, und das Löschen oder Sperren der Aufnahme entfernt sie nicht. Sieh danach in dem Ordner nach, wenn du etwas Privates löschst oder sperrst.

Bekannt: Ist ein Sicherungsort eingeschaltet und ein anderer ausgeschaltet oder entfernt, kann die Löschfrage trotzdem sagen, dass die Sicherung gelöscht wird, während die Kopie an dem anderen Ort bleibt.

Noch nicht geprüft: Das meiste Neue wurde nur auf einem Emulator ausprobiert (auf einem echten Handy: das Update über 0.12.0, die Übertragung mit einem Computer und das Widget). Ebenfalls nicht geprüft: faltbare Handys, Bluetooth- und USB-Mikrofone, Bluetooth-Regeln, Senden über Bluetooth, TalkBack, das Wiederherstellen einer Sicherung auf einem echten Handy, echte Nextcloud- und S3-Dienste und die neuen Sprachen durch Menschen, die sie sprechen. Diese Korrekturen wurden nicht einmal auf einem Emulator ausprobiert: Android leert seinen Cache während einer langen Aufgabe, schnell hintereinander angetippte Marker und der Papierkorb nach einem Uhrsprung. Wenn etwas schiefgeht, eröffne ein [Issue](https://github.com/solvaris-studio/hed-recorder/issues), ohne Aufnahmen oder Transkripte darin.

## 0.12.0

Die erste öffentliche Beta.

**Bewahre von Aufnahmen, die du auf keinen Fall verlieren darfst, eine weitere Kopie auf.** Hed legt selbst eine in `Recordings/Hed` an und kann eine verschlüsselte Sicherung führen.

- Android 12 oder neuer, 64-Bit-ARM.
- Verschlüsselte Sicherung in einen Ordner, auf deinen eigenen Computer oder auf einen Nextcloud-, WebDAV- oder S3-Speicher deiner Wahl. Aus, bis du sie einschaltest.
- Die Transkription braucht ein Modell mit 874 MB. Hed lädt es herunter, wenn du darauf tippst, nur über Wi‑Fi.
- Der Teil, der auf einem Computer zu Hause läuft, ist experimentell.

Noch nicht geprüft: faltbare Handys, Bluetooth- und USB-Mikrofone und ein vollständiger Hörtest mit TalkBack. Wenn etwas schiefgeht, eröffne ein [Issue](https://github.com/solvaris-studio/hed-recorder/issues), ohne Aufnahmen oder Transkripte darin.
