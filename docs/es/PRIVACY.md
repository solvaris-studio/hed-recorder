# Política de privacidad

Si esta traducción y el texto en inglés difieren, se aplica el texto en inglés.

Hed Recorder, de Solvaris. Último cambio: 24 de diciembre de 2026.

[English](../../PRIVACY.md)

**En resumen:** no recibimos nada de ti. En Hed no hay cuentas, ni servidores nuestros, ni anuncios, ni analíticas, ni informes automáticos de fallos. Las grabaciones se quedan en tu teléfono, salvo que tú las envíes a algún sitio.

## Qué se guarda en tu teléfono

- Grabaciones, transcripciones, resúmenes, títulos, etiquetas y ajustes, en el almacenamiento privado de la app.
- Una segunda copia de cada grabación en la carpeta `Recordings/Hed`, para que se conserve aunque desinstales la app. Esta copia contiene también el título, las etiquetas, la carpeta, los marcadores y las notas, la transcripción, el resumen y los textos creados a partir de ellos. No está cifrada, y otras apps con permiso para leer archivos de audio pueden leerla. Puedes moverla o desactivarla en Settings.
- Las grabaciones que bloqueas se cifran en el teléfono y no tienen esa copia.
- Cómo suena la voz de las personas, solo si activas el reconocimiento de hablantes. Es información biométrica. Al borrar una grabación se borra también lo que se aprendió de ella, y al desactivar el reconocimiento se borra del teléfono toda esa información.

## Qué puede salir del teléfono, y solo cuando tú lo decides

| Qué | Adónde | Cuándo |
|---|---|---|
| Sonido y texto | Tu propio ordenador en casa | Después de vincularlo escaneando un código. La conexión está cifrada |
| Una copia de seguridad | Tu ordenador o una carpeta que elijas | Después de activarla. Cifrada de forma predeterminada. Cómo suena la voz de las personas solo se incluye si lo pides por separado |
| Una copia de seguridad cifrada | Un servicio que elijas: Dropbox, Google Drive, Nextcloud u otro servidor WebDAV, o almacenamiento S3 como Backblaze B2, Cloudflare R2, Wasabi, Amazon S3 o tu propio servidor | Después de añadirlo en Settings. Nada se envía allí sin cifrar. Cómo suena la voz de las personas solo se incluye si lo pides por separado |
| Todo lo que guarda Hed | Tu teléfono nuevo | Cuando usas la función de transferencia del propio Android para pasar a un teléfono nuevo, si incluye Hed. Hed no cifra esta transferencia, pero las grabaciones bloqueadas siguen cifradas |
| Sonido o texto, sin cifrar | Una carpeta que elijas para una regla | Cada vez que se ejecuta esa regla, sin que toques nada |
| Una grabación o un texto | Una app que elijas | Cuando tocas Share o Export |
| Texto sobre una grabación, nunca sonido | Una dirección web que aprobaste para una regla | Cuando se ejecuta una regla que usa la dirección. Antes de aprobarla, ves un ejemplo de lo que se enviará |
| Una solicitud de un archivo | GitHub | Cuando tocas para descargar un modelo |
| Una solicitud de la lista de versiones | GitHub | Cuando tocas para buscar una actualización |

En los dos últimos casos no se envía nada sobre ti ni sobre tus grabaciones. Como cualquier sitio web, GitHub ve tu dirección IP. Se aplica su propia política: https://docs.github.com/site-policy/privacy-policies/github-general-privacy-statement

Un servicio que guarda tu copia de seguridad recibe tus datos de acceso a él y archivos cifrados que solo abre tu clave de recuperación. No puede ver qué hay en ellos, pero sí cuántos son, qué tamaño tienen, cuándo llegan y la dirección IP de tu teléfono. Cuando añades o pruebas un lugar, Hed también le envía un archivo de prueba diminuto, sin nada sobre ti, y lo borra. Se aplica la política del propio servicio. Dropbox y Google Drive solo están en las versiones de Hed compiladas con ellos.

En Settings hay una lista de lo que Hed ha enviado por la red: a tu ordenador, a los servicios que guardan tu copia de seguridad y a las direcciones de las reglas. No incluye lo que compartes o exportas, ni los archivos de prueba, ni los archivos que una regla o una copia de seguridad escribe en una carpeta. El propio Android puede mostrar o guardar cosas según sus propios ajustes, como las notificaciones.

## Permisos

- **Micrófono:** para grabar, para una prueba de tres segundos antes de una grabación cuando tú la pides, y para la grabación retroactiva ("Look-back recording"), solo mientras la tengas activada. En ese modo, el micrófono queda abierto y Hed conserva como máximo los últimos cinco minutos, y únicamente en la memoria RAM. Pasan a formar parte de la siguiente grabación, tanto si la inicias tú como si la inicia una de tus reglas; si no hay grabación, se descartan. Hed muestra una notificación mientras graba y mientras la grabación retroactiva está activada, salvo que hayas desactivado sus notificaciones.
- **Notificaciones:** para mostrar que se está grabando y para detener la grabación.
- **Huella o código del teléfono:** para abrir lo que bloqueaste. Hed nunca los ve, solo recibe el sí o el no de Android.
- **Internet y red local:** solo para lo que aparece en la tabla de arriba.
- **Archivos de audio:** solo si pides recuperar grabaciones de una instalación anterior.
- **Calendario, Bluetooth, alarmas exactas:** solo si creas una regla que los necesite.

## Otras personas en tus grabaciones

Tú decides qué grabar y qué hacer con ello, y eres responsable de cumplir la ley del lugar donde estás. No tenemos acceso a tus grabaciones, así que no podemos abrirlas, cambiarlas ni borrarlas para nadie.

## Borrar

Cuando borras una grabación, pasa a la papelera durante 30 días, aunque también puedes eliminarla al momento. Cuando se elimina, se borra también su copia en `Recordings/Hed`. La siguiente copia de seguridad la borra de todos los lugares donde la copia de seguridad está activada. Un lugar que desactivaste o reemplazaste conserva lo que tiene hasta que lo borres allí. En tu propio ordenador, un archivo de copia de seguridad borrado espera otros 30 días en una carpeta llamada `removed`. Un servicio también puede conservar un tiempo los archivos borrados, según sus propios ajustes. Los archivos que compartiste o exportaste se quedan donde están.

Al desinstalar la app se borra todo lo que hay en ella. Las copias en `Recordings/Hed` y tus copias de seguridad se conservan hasta que las borres.

## Cambios y contacto

Los cambios en esta política aparecen en el historial de este archivo. Preguntas: https://github.com/solvaris-studio/hed-recorder/issues. Los issues son públicos, así que no incluyas información privada.
