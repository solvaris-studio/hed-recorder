# Política de privacidad

Si esta traducción y el texto en inglés difieren, se aplica el texto en inglés.

Hed Recorder, de Solvaris. Último cambio: 25 de diciembre de 2026.

[English](../../PRIVACY.md)

**En resumen:** no recibimos nada de ti. En Hed no hay cuentas, ni servidores nuestros, ni anuncios, ni analíticas, ni informes automáticos de fallos. Las grabaciones se quedan en tu teléfono, salvo que tú las envíes a algún sitio.

## Qué se guarda en tu teléfono

- Grabaciones, transcripciones, resúmenes, títulos, etiquetas y ajustes, en el almacenamiento privado de la app.
- Una segunda copia de cada grabación en la carpeta `Recordings/Hed`, para que se conserve aunque desinstales la app. Esta copia contiene también el título, las etiquetas, la carpeta, los marcadores y las notas, la transcripción, el resumen y los textos creados a partir de ellos. Su sonido es el original y su texto está completo, así que las partes que cortaste u ocultaste se siguen oyendo y leyendo en ella. No está cifrada, y otras apps con permiso para leer archivos de audio pueden leerla. Puedes moverla o desactivarla en Settings.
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
| Una grabación o un texto. Con todo dentro, una grabación lleva además su nombre, carpeta, etiquetas, marcadores, texto y resumen, sin cifrar | Una app que elijas | Cuando tocas Share o Export |
| La lista de tus grabaciones, y las que descargues, con todo dentro. Sin grabaciones bloqueadas ni partes ocultas; las partes que cortaste van dentro | Un ordenador de tu red, en su navegador | Solo mientras la pantalla de transferencia está abierta, después de escribir el código que muestra el teléfono. La conexión está cifrada |
| Texto sobre una grabación, nunca sonido | Una dirección web que aprobaste para una regla | Cuando se ejecuta una regla que usa la dirección. Antes de aprobarla, ves un ejemplo de lo que se enviará |
| Una solicitud de un archivo | GitHub | Cuando tocas para descargar un modelo |
| Una solicitud de la lista de versiones | GitHub | Cuando tocas para buscar una actualización |

En los dos últimos casos no se envía nada sobre ti ni sobre tus grabaciones. Como cualquier sitio web, GitHub ve tu dirección IP. Se aplica su propia política: https://docs.github.com/site-policy/privacy-policies/github-general-privacy-statement

Una grabación con todo dentro, tanto si la descargas en el navegador como si la envías con Share, es un solo archivo: el sonido con su nombre, carpeta, etiquetas, marcadores y notas, la transcripción, el resumen y los textos creados a partir de ellos. El archivo no está cifrado. También indica cuándo se hizo la grabación (fecha, hora y zona horaria) y cuándo se puso en pausa o se interrumpió. Las partes que cortaste también van dentro, con su sonido y sus palabras, y un reproductor corriente las reproduce. Las partes ocultas nunca van: en su lugar suena un tono, sus palabras se sustituyen en el texto y sus marcadores se quitan, y una grabación con partes ocultas viaja sin el resumen ni los textos creados a partir de ella. Cómo suena la voz de las personas no se incluye. Las grabaciones bloqueadas no se envían de esta forma.

Un servicio que guarda tu copia de seguridad recibe tus datos de acceso a él y archivos cifrados que solo abre tu clave de recuperación. No puede ver qué hay en ellos, pero sí cuántos son, qué tamaño tienen, cuándo llegan y la dirección IP de tu teléfono. Cuando añades o pruebas un lugar, Hed también le envía un archivo de prueba diminuto, sin nada sobre ti, y lo borra. Se aplica la política del propio servicio. Dropbox y Google Drive solo están en las versiones de Hed compiladas con ellos.

En Settings hay una lista de lo que Hed ha enviado por la red: a tu ordenador (incluida cada grabación que un ordenador descarga en su navegador), a los servicios que guardan tu copia de seguridad y a las direcciones de las reglas. No incluye lo que compartes o exportas, ni los archivos de prueba, ni los archivos que una regla o una copia de seguridad escribe en una carpeta, ni la lista de grabaciones que muestra el navegador. El propio Android puede mostrar o guardar cosas según sus propios ajustes, como las notificaciones.

## Permisos

- **Micrófono:** para grabar, para una prueba de tres segundos antes de una grabación cuando tú la pides, y para la grabación retroactiva ("Look-back recording"), solo mientras la tengas activada. En ese modo, el micrófono queda abierto y Hed conserva como máximo los últimos cinco minutos, y únicamente en la memoria RAM. Pasan a formar parte de la siguiente grabación, tanto si la inicias tú como si la inicia una de tus reglas; si no hay grabación, se descartan. Hed muestra una notificación mientras graba y mientras la grabación retroactiva está activada, salvo que hayas desactivado sus notificaciones.
- **Notificaciones:** para mostrar que se está grabando y para detener la grabación.
- **Huella o código del teléfono:** para abrir lo que bloqueaste. Hed nunca los ve, solo recibe el sí o el no de Android.
- **Internet y red local:** solo para lo que aparece en la tabla de arriba, y para recibir los archivos que envías desde un ordenador mientras la pantalla de transferencia está abierta.
- **Archivos de audio:** solo si pides recuperar grabaciones de una instalación anterior.
- **Calendario, Bluetooth, alarmas exactas:** solo si creas una regla que los necesite.
- **Estado de la red:** para saber si estás en Wi-Fi y si la conexión es de uso medido. La copia de seguridad en un servicio espera una conexión que no sea de uso medido (normalmente Wi-Fi), salvo que permitas los datos móviles; un modelo se descarga de la página del proyecto solo por una conexión Wi-Fi o por cable que no sea de uso medido; y una regla puede depender del Wi-Fi. En la transferencia con un ordenador sirve además para encontrar la dirección del teléfono en tu red y para detenerse cuando esa red se pierde o cambia.
- **Arranque tras reiniciar o actualizar:** para guardar una grabación que se cortó y para volver a programar las tareas y tus reglas.
- **Trabajo en segundo plano:** para seguir grabando, reproduciendo o terminando tareas largas con la pantalla apagada, con una notificación.
- **Vibración:** para que notes que una grabación ha empezado o se ha detenido.

## Otras personas en tus grabaciones

Tú decides qué grabar y qué hacer con ello, y eres responsable de cumplir la ley del lugar donde estás. No tenemos acceso a tus grabaciones, así que no podemos abrirlas, cambiarlas ni borrarlas para nadie.

## Borrar

Cuando borras una grabación, pasa a la papelera durante al menos 30 días, aunque también puedes eliminarla al momento. Cuando se elimina, se borra también su copia en `Recordings/Hed`. La siguiente copia de seguridad la borra de todos los lugares donde la copia de seguridad está activada. Hay dos excepciones. Mientras otro teléfono gestiona una copia de seguridad (o la gestionaba este teléfono antes de reinstalar la aplicación), este teléfono no borra nada allí hasta que elijas continuar esa copia desde aquí. Y el audio que otro teléfono que comparte la copia quitó de sí mismo no se borra de allí hasta que elijas borrarlo. Un lugar que desactivaste o reemplazaste conserva lo que tiene hasta que lo borres allí. En tu propio ordenador, un archivo de copia de seguridad borrado espera otros 30 días en una carpeta llamada `removed`. Un servicio también puede conservar un tiempo los archivos borrados, según sus propios ajustes. Los archivos que compartiste o exportaste, o que descargó un ordenador, se quedan donde están.

Puedes quitar del teléfono el audio de una grabación para liberar espacio, después de que una copia de seguridad fuera del teléfono se haya leído de vuelta y sea idéntica. También se quita la segunda copia del almacenamiento del propio teléfono de la que Hed lleva registro en ese momento, como la de `Recordings/Hed`, y entonces el audio está donde elegiste hacer la copia de seguridad. Una copia en una tarjeta de memoria, con otra aplicación o de la que Hed ya no lleva registro (por ejemplo, de antes de volver a instalar la app) se queda allí. Antes de quitar el audio, se añade a esa copia de seguridad un pequeño archivo, para que otro teléfono que continúe con la misma copia no borre el audio. Una grabación así permanece en la papelera hasta que la elimines tú.

Al desinstalar la app se borra todo lo que hay en ella. Las copias en `Recordings/Hed` y tus copias de seguridad se conservan hasta que las borres.

## Cambios y contacto

Los cambios en esta política aparecen en el historial de este archivo. Preguntas: https://github.com/solvaris-studio/hed-recorder/issues. Los issues son públicos, así que no incluyas información privada.
