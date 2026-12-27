[English](../../CHANGELOG.md) · [עברית](../he/CHANGELOG.md) · [العربية](../ar/CHANGELOG.md) · [Deutsch](../de/CHANGELOG.md) · **Español** · [Français](../fr/CHANGELOG.md) · [Português](../pt-BR/CHANGELOG.md) · [Русский](../ru/CHANGELOG.md)

# Registro de cambios

## 0.21.0

La tercera beta pública.

**Guarda otra copia de las grabaciones que no puedes permitirte perder.** Hed hace una por sí sola en `Recordings/Hed`, y puede mantener una copia de seguridad cifrada.

A continuación figuran todos los cambios desde la 0.20.0.

### Novedades

- **Tus propios tipos de grabación.** Créalos en Ajustes, en Tipos de grabación, y define la calidad y el micrófono de cada uno. Las reglas y las carpetas inteligentes pueden usarlos. Se guardan en el archivo de ajustes y en la copia de seguridad.
- A un tipo propio se le puede cambiar el nombre. Las reglas y las carpetas inteligentes que lo usan siguen el nombre nuevo; las grabaciones hechas antes conservan el antiguo. Un tipo también se puede eliminar, y sus grabaciones conservan su nombre.
- **Elige qué tipos muestra la pantalla de grabación.** Cada tipo tiene un interruptor, y siempre queda al menos uno.
- **Cancela una grabación empezada por error:** un botón con una papelera en la pantalla de grabación, que pregunta antes, y un botón "Cancelar" en la notificación durante los primeros 30 segundos (después, en el mismo lugar está "Marcador"). El "Cancelar" de la notificación no pregunta.
- Una grabación cancelada va a la papelera durante 30 días. No se hace ninguna copia de ella fuera de la app, y las reglas no actúan sobre ella.
- Cuando vuelves a la app después de cancelar, una barra lo dice y ofrece restaurarla.

### Cambios

- **Transferencia al PC** pasó del menú de la lista de grabaciones a Ajustes, en Copia de seguridad y restauración. "Atrás" vuelve allí.
- Nombres más cortos en Ajustes, como "Transcripción" en lugar de "Transcripción y resumen", y "Transferencia al PC" en lugar de "Transferir con un ordenador".
- Se quitaron la mayoría de las líneas de explicación de las filas de Ajustes, y de la fila de restauración de la página de copia de seguridad.
- El aviso sobre la clave perdida de las grabaciones bloqueadas es ahora una línea propia en la página de privacidad.

### Correcciones

#### Grabar y guardar

- Guardar una grabación ya no espera a que se copie toda la biblioteca.
- Pulsar Grabar justo después de detener ya no se ignora: la grabación empieza cuando la anterior se cierra.
- Una codificación que falla ya no deja un archivo a medias.

#### Reglas, copia de seguridad y transcripción

- Abrir la app ya no detiene y vuelve a iniciar una regla o una copia de seguridad en marcha.
- Una regla que pidió grabar mientras se grababa otra cosa se anota en el diario como ocupado.
- Una regla que se está editando no se pierde después de un bloqueo o de una grabación.
- No se pasa por alto un cambio hecho en una grabación mientras una regla la lee.
- La lista de textos en espera de transcripción ya no pierde uno cuando dos acciones la actualizan a la vez.

#### Compartir, restaurar y transferir

- Un archivo compartido con la app no se vuelve a importar cuando la app se abre desde las apps recientes.
- Una restauración toma el archivo de ajustes más reciente.
- Una subida desde el navegador espera su turno y no falla.
- Una subida al ordenador de casa que lleva 60 segundos atascada se detiene.
- El servidor del ordenador de casa dice por qué cuando rechaza un archivo.

#### Velocidad e informes

- Guardar la posición de reproducción ya no vuelve a leer toda la grabación.
- Un informe de fallo indica ahora el lugar exacto del código.


Android 12 o posterior, ARM de 64 bits. Se instala encima de la 0.20.0 y conserva tus grabaciones.

Problema conocido, también en la 0.20.0: si el teléfono se apaga de repente, puede quedar una copia de más en `Recordings/Hed`, y eliminar o bloquear la grabación no la quita. Después de eso, mira en la carpeta cuando elimines o bloquees algo privado.

Problema conocido, también en la 0.20.0: cuando un destino de copia de seguridad está activado y otro está desactivado o quitado, la pregunta al eliminar puede seguir diciendo que se eliminará la copia de seguridad, mientras que la copia de ese otro lugar se queda.

Aún sin comprobar: los cambios de esta versión se probaron en un emulador, en hebreo y en inglés. En un teléfono real solo se comprobaron la actualización y la apertura de la app. Sin comprobar: los demás idiomas en pantalla, y la transferencia con un ordenador desde su nuevo sitio.

## 0.20.0

La segunda beta pública.

**Guarda otra copia de las grabaciones que no puedes permitirte perder.** Hed hace una por sí sola en `Recordings/Hed`, y puede mantener una copia de seguridad cifrada.

A continuación figuran todos los cambios desde la 0.12.0.

### Novedades

#### Transferir con un ordenador

- Una pantalla nueva, "Transferir con un ordenador", en el menú de la lista de grabaciones. Un navegador en un ordenador de la misma red Wi‑Fi o por cable descarga grabaciones del teléfono y le envía archivos. No se instala nada en el ordenador.
- La pantalla muestra la dirección completa que hay que escribir en el navegador.
- La conexión está cifrada (HTTPS) con un certificado que creó el teléfono, así que el navegador dice que no es privada. La pantalla muestra la huella del certificado, para compararla antes de continuar.
- El certificado se crea una sola vez, su clave se queda en el almacén seguro de claves del teléfono y se usa el mismo puerto cuando está libre, así que la dirección se mantiene y el navegador puede recordar el teléfono.
- Un código de seis cifras que se muestra en el teléfono deja entrar a un navegador, una vez. Después el código se oculta y aparece "Empezar de nuevo". A otro navegador que abra la dirección se le dice que vuelva a empezar en el teléfono. Cinco códigos incorrectos detienen la transferencia.
- Funciona solo por Wi‑Fi o por una red de cable, y solo para dispositivos de esa misma red. Nunca por datos móviles ni dentro de una VPN.
- Funciona solo mientras su pantalla está abierta. Salir de la pantalla, cambiar de app, bloquear, que otra pantalla la cubra, apagar la pantalla o empezar una grabación la detiene. Mientras tanto, la pantalla del teléfono permanece encendida.
- También se detiene tras diez minutos sin uso, o cuando la red se pierde o cambia. El teléfono dice por qué se detuvo (sin Wi‑Fi, diez minutos sin uso, demasiados códigos incorrectos o que no se pudo iniciar), y ofrece empezar de nuevo.
- La pantalla muestra si está esperando al ordenador, conectada, enviando o recibiendo, y cuántas grabaciones se enviaron.
- La pantalla dice que las grabaciones bloqueadas no se muestran, que los pasajes ocultos se envían como un tono, que los pasajes cortados también viajan y que esto solo se debe usar en una red de confianza.
- En Android 17 pide permiso para comunicarse con dispositivos de la red local.
- La página del ordenador lista las grabaciones con sus nombres y detalles, sin las bloqueadas. Marca las que tienen los pasajes cortados dentro del archivo y las que tienen los pasajes ocultos como un tono. Está en el idioma de la app, de derecha a izquierda cuando hace falta.
- Puedes descargar una grabación, o las elegidas (todas si no eliges ninguna) en un solo archivo ZIP, `Hed.zip`, donde los nombres iguales se numeran. Cada archivo lleva dentro su nombre, marcadores, texto y resumen.
- Los archivos se envían al teléfono eligiéndolos o arrastrándolos a la página. Van uno tras otro y esperan su turno mientras hay otra transferencia en curso, y el navegador avisa antes de que salgas de la página a la mitad.
- Los archivos de un ordenador solo se añaden. En el teléfono no se cambia el nombre ni se quita nada.
- De cada archivo, la página dice qué pasó con él: añadido, ya está en el teléfono o en su papelera, no tiene sonido, no se pudo leer, no queda espacio, detenido en el teléfono o aún sin terminar (entonces mira en el teléfono).
- El teléfono incorpora los archivos en un trabajo en segundo plano, así que termina aunque salgas de la pantalla. Un archivo se rechaza cuando no hay espacio suficiente, y siempre se deja sitio para una grabación en curso.

#### Compartir con todo dentro

- Un interruptor nuevo en la ventana de exportación, "Con todo dentro": un solo archivo con el audio, el nombre, la carpeta, las etiquetas, los marcadores, las notas, la transcripción, el resumen y los textos hechos a partir de ellos.
- Se comparte mediante la hoja para compartir del teléfono, así que también por Bluetooth. No hay formato que elegir ni opción de guardar en una carpeta.
- El archivo no está cifrado. La ventana lo dice, y dice qué pasa con los pasajes cortados y ocultos.
- Los pasajes que cortaste están dentro del archivo, sonido y palabras, y un reproductor normal los reproduce.
- Con pasajes ocultos, el audio se hace de nuevo con un tono en su lugar, sus palabras se sustituyen, sus marcadores se omiten y no se incluyen el resumen ni los textos escritos. Ese archivo recibe un identificador propio, así que nunca se toma por el original, y si se incorpora el mismo dos veces, se detecta.
- Las grabaciones bloqueadas, en la papelera o sin terminar, y las que no tienen su audio en el teléfono, nunca salen así. No se entrega nada si una grabación se bloqueó, se movió a la papelera o se editó mientras se creaba su archivo.
- Solo viaja lo actual: no los títulos ni los marcadores que sustituiste o eliminaste, ni las tareas que rechazaste.
- Se muestra el progreso mientras se crean los archivos, y la vista previa muestra también el texto cortado.
- Hed incorpora un archivo así con sus detalles, como una grabación nueva: desbloqueada, fuera de la papelera y con las tareas solo como sugerencias. Lo que no se puede leer en él se omite.
- Incorporar un archivo del propio Hed con exactamente el mismo audio devuelve el sonido a una grabación cuyo audio se quitó del teléfono, y saca esa grabación de la papelera si está allí. Una carpeta vigilada deja donde está la que está en la papelera, y no ejecuta reglas sobre el audio que devolvió.
- Si el audio de la grabación existente no está en el teléfono y el archivo contiene otro audio con el mismo identificador, el archivo entra como una grabación aparte, salvo que la existente esté bloqueada. Mientras el audio siga en el teléfono, de ese archivo se informa que ya está allí.

#### Liberar espacio

- Una página nueva, que se abre desde la pantalla Almacenamiento, quita del teléfono el audio de las grabaciones que elijas. El nombre, la transcripción, el resumen, las notas y los marcadores se quedan.
- Solo ofrece grabaciones que tienen copia de seguridad fuera del teléfono: en un ordenador de casa, un servidor o un servicio en la nube. Una carpeta no cuenta. Las más grandes van primero, cada una con el lugar donde tiene la copia, con "Seleccionar todo" y un botón que muestra cuánto se liberará.
- Dice por qué no se puede quitar nada y cuántas grabaciones cambiaron desde la última copia de seguridad, y ofrece "Hacer copia ahora".
- Antes de quitar, dice que la única copia estará en la copia de seguridad, cuánto se descargará para comprobarlo, que guardes la clave de recuperación y cuántas de las grabaciones elegidas no tienen transcripción.
- Cada descripción y cada parte del audio se vuelven a leer de la copia de seguridad y se comparan las huellas. El audio solo se quita si la grabación no cambió desde entonces, no está bloqueada y no está en la papelera.
- La segunda copia del teléfono se va con él, también una más antigua que quedó en otra carpeta y una guardada a través de Downloads. Avisa si aún hay copias en el teléfono fuera de la app, Android te pide que quites las que solo tú puedes quitar, y se informa de una copia cuya dirección no se puede leer.
- Quitar y recuperar son trabajos que se pueden cancelar. Cada uno termina con un mensaje, como cuántas grabaciones se quitaron y cuánto se liberó.
- Una grabación que no se quitó aparece con el motivo: cambió desde la copia de seguridad, no hubo respuesta, la copia no coincide, otro teléfono gestiona la copia de seguridad, esperando Wi‑Fi, archivo dañado, no se pudieron modificar los archivos, o bloqueada, en la papelera o transcribiéndose.
- El audio vuelve desde la misma página, desde el botón de la lista o desde el reproductor, con un mensaje claro cuando no se encuentra, la copia de seguridad no responde, hace falta Wi‑Fi o falta espacio. Solo se acepta si es el mismo archivo byte por byte, y se escribe aparte antes de ocupar su sitio.
- En la lista, una grabación así se marca como "Audio solo en la copia de seguridad", y su botón de reproducción pasa a ser "Recuperar el audio". Al abrirla se muestra un panel en lugar de la onda, los controles y la edición. La transcripción, las notas y los marcadores se quedan.
- Exportar, compartir, dividir, guardar como nueva, unir, nivelar, citar y transcribir piden recuperar antes el audio. Tampoco se puede bloquear antes de eso.
- La transcripción automática, y la transcripción de una selección, se saltan esas grabaciones (una selección dice cuántas). Las reglas que necesitan el audio las saltan y escriben el motivo en el diario.
- En la papelera, una grabación así nunca se borra automáticamente a los 30 días, y los 30 días vuelven a empezar cuando regresa el audio. Al moverla a la papelera se explica esto, su fila en la papelera dice que se queda, y la pregunta antes de eliminarla definitivamente añade que el audio que solo existe en la copia de seguridad también se elimina allí, y que no quedará nada de ella. Vaciar la papelera desde la pantalla Almacenamiento pregunta lo mismo.
- Los detalles de la grabación dicen cuándo se quitó el audio, dónde tenía la copia de seguridad y que no se puede comprobar mientras no esté en el teléfono.
- Una copia de seguridad nunca envía, sustituye ni elimina el audio guardado de una grabación así. Sigue actualizando su descripción, y queda marcada como la que tiene la única copia.
- Cada destino de copia de seguridad dice cuándo el audio quitado ya no se encuentra allí (y pide atención), cuántas grabaciones no se le enviaron porque su audio no está en el teléfono y cuántas que eliminaste aquí siguen guardadas para otro teléfono, con "Eliminar también de esta copia". Ese sí abarca solo las grabaciones por las que se te preguntó.
- Una restauración devuelve solo el audio a las grabaciones que están en el teléfono sin él, y no cambia nada más en ellas.
- Antes de desactivar un destino o la copia de seguridad, de desconectar el ordenador o emparejar otro, o de empezar una copia nueva o cifrada, la app dice cuántas grabaciones tienen un audio que solo existe allí.
- Una copia de seguridad nueva, el cifrado o una clave nueva se retienen mientras el audio quitado solo esté en la copia actual. "Empezar de todos modos" pregunta una segunda vez. La clave de la copia anterior se conserva, así que el audio aún puede volver desde ella, y al eliminar una grabación así se dice que allí no se elimina.
- Un teléfono que se hace cargo de una copia de seguridad no borra el audio que el otro teléfono quitó de sí mismo.
- Si dos teléfonos usan una misma copia de seguridad, actualiza primero los dos: la 0.12.0 no sabe que el otro teléfono quitó el audio, y aún puede eliminarlo de la copia.

#### Carpetas inteligentes

- Una carpeta inteligente es una búsqueda guardada cuyo contenido se actualiza solo. Las carpetas inteligentes se crean, se renombran, se cambian y se eliminan en la página Carpetas y etiquetas. Eliminar una quita solo la búsqueda.
- Condiciones: palabras (cada una tiene que estar en el nombre, el tipo de grabación, la carpeta, las etiquetas, la fecha, el resumen o la transcripción), etiquetas que deben estar todas, cualquiera de varios tipos de grabación (también las importadas y las editadas), una carpeta, solo favoritas, una fecha (en cualquier momento, los últimos 7, 30 o 365 días, o entre dos fechas) y la duración mínima y máxima en minutos.
- No se guarda sin un nombre y al menos una condición, con un nombre ya en uso, ni con un intervalo de duración o de fechas al revés.
- La página muestra cuántas grabaciones encuentra cada una y su duración total. Cada una es además un botón encima de la lista de grabaciones que se combina con los demás filtros, y al tocarla en la página se abre la lista filtrada por ella. La búsqueda por significado se queda dentro de ella.
- "Los últimos tantos días" avanza con la fecha. Las grabaciones bloqueadas y la papelera nunca aparecen.
- Renombrar una carpeta o una etiqueta actualiza las carpetas inteligentes que la buscan (deshacer las devuelve a como estaban), y al quitar una se avisa de qué carpetas inteligentes ya no encontrarán nada.
- Forman parte de la copia de seguridad y del archivo de ajustes, y vuelven desde ambos. La que no se puede leer se salta.

#### Idiomas

- Las pantallas están ahora también en español, árabe, ruso, francés, alemán y portugués de Brasil, ocho idiomas en total. La transcripción sigue siendo para el hebreo.
- Se puede elegir un idioma solo para Hed en los ajustes de idioma por app de Android.
- Las etiquetas de una regla también se pueden separar con una coma árabe.

#### Otras novedades

- Cada uno de los botones de marcador, nota, nombre, texto en vivo y micrófono de la pantalla de grabación se puede ocultar en Ajustes. Pausar y detener siempre están, y un botón de marcador oculto deja su sitio vacío, así que no se mueven. La elección forma parte del archivo de ajustes y de la copia de seguridad.
- Un aviso nuevo, "No se graba desde Bluetooth", dice cuándo no se está usando el micrófono Bluetooth elegido, mientras la app sigue intentándolo.
- Las transcripciones, los resúmenes y otros textos que pediste se guardan ahora en una cola de espera. Ya no se pierden cuando la app se cierra o el teléfono se reinicia: continúan cuando se abre la app, y también mientras el teléfono se carga con batería suficiente.
- Una petición que el ordenador de casa no pudo atender porque no respondía, estaba ocupado, lleno o fallaba se conserva y se vuelve a pedir más tarde. La que intentó y no pudo hacer se envía tres veces y después se marca como fallida. La que se empezó tres veces sin que se hiciera nada espera a "intentar de nuevo".
- Cuando se acaba el tiempo diario de Android para tareas largas, lo terminado se conserva, el resto no se cancela y continúa al abrir la app, y un mensaje lo dice. "Intentar de nuevo" en una notificación, cuando Android no deja empezar el trabajo, conserva la petición hasta que se abre la app.
- Un mensaje de voz compartido que se abre en "Transcribir sin guardar" pasa al principio de la cola.
- Con un lector de pantalla, la barra de avance del reproductor ofrece saltar el número de segundos elegido y saltar al marcador o parada anterior o siguiente (nombrados con su momento), y en las herramientas de edición también pasos de un segundo y de una décima de segundo.
- Un lector de pantalla lee el código de transferencia cifra por cifra.

### Cambios

- El aviso sobre una grabación que espera a guardarse dice que liberes espacio si el almacenamiento está lleno, y tiene un botón que abre el almacenamiento del teléfono.
- La explicación del botón de marcador de los auriculares dice que, con un micrófono Bluetooth, los auriculares pueden tratarlo como un botón de llamada, y entonces no se añade ningún marcador.
- La app mantiene 8 MB de reserva, para que mover a la papelera, borrar y actualizar la lista sigan funcionando en un teléfono lleno.
- Después de borrar, la app dice cuándo puede haber quedado una copia de la grabación fuera de ella.
- Vaciar la papelera desde la pantalla Almacenamiento hace la misma pregunta que eliminar desde la papelera, con el tamaño.
- Los textos para hacerse cargo de una copia de seguridad, empezar una aparte y cifrar dicen con más exactitud qué se vuelve a enviar y qué se queda solo en la copia antigua, y que una copia antigua sin cifrar sigue así.
- El mensaje sobre una clave de recuperación perdida dice que primero recuperes el audio que solo está en la copia de seguridad, con la clave que anotaste.
- La página de transcripción dice que la transcripción está hecha para el hebreo.
- En la ventana de hablantes, mover un párrafo a otro hablante se ve y se lee como una acción, con una flecha, y no como algo que marcar.
- Eliminar una regla también olvida qué archivos de su carpeta vigilada había visto o intentado.
- La parte de la onda de sonido que aún no se ha reproducido se ve mejor, también en la barra de avance, y un tramo en silencio de la onda de grabación tiene una línea debajo, así que no depende solo del color.

### Correcciones

#### Grabar y guardar

- Terminar un guardado, activar o desactivar la escucha hacia atrás o un inicio fallido ya no quitan la protección (la notificación y mantener despierto el procesador) a otro guardado que sigue en marcha.
- Un guardado llega hasta el final aunque Android cierre el servicio de grabación.
- Una grabación iniciada desde el widget o el ajuste rápido justo cuando terminaba un guardado ya no la detiene la limpieza de ese guardado, y empezar justo después de detener ya no choca con la detención.
- Una grabación que no se pudo convertir en archivo ya no desaparece en silencio. Las pestañas de grabar y de la lista muestran cuántas esperan a guardarse, con un toque para intentarlo de nuevo, y una notificación lo dice.
- Un guardado que falló por falta de espacio se vuelve a intentar cuando se libera espacio.
- La app ya no dice que todo se guardó mientras un guardado está en espera o ha fallado. Solo dice que una grabación interrumpida se guardó si de verdad fue así, y retira un aviso anterior de "guardado hasta aquí" cuando falla el guardado.
- Pulsar grabar con el almacenamiento completamente lleno dice que no hay espacio en lugar de hacer fallar la grabadora, y una grabación que no consigue empezar no deja una carpeta vacía.
- Un error inesperado al terminar una grabación ya no cierra la grabadora, lo que podía llevarse consigo una grabación en curso, y ya no vuelve a hacerlo cada vez que se inicia la app.
- Los fragmentos de audio sin procesar solo se eliminan después de leer los detalles de la grabación terminada.
- El trabajo en segundo plano que rescata grabaciones sin terminar ya no espera para siempre cuando una de ellas no se puede guardar.
- La escritura de un archivo pequeño que falla con el disco lleno ya no deja su archivo temporal.
- Una grabación o una escucha hacia atrás pedida antes de permitir el micrófono empieza igualmente si entretanto se reconstruyó la pantalla, por ejemplo al girar el teléfono.
- Con una biblioteca grande, pulsar grabar ya no espera a la comprobación de grabaciones sin terminar.
- El aviso de "no se ha oído nada" ya no salta en el momento en que termina una llamada larga.
- Una grabación en pausa deja que el teléfono duerma, salvo que tenga una hora fijada para detenerse, en lugar de gastar la batería.
- Una pantalla de grabación minimizada sigue minimizada al girar el teléfono.

#### Micrófono y Bluetooth

- Elegir un micrófono Bluetooth abre ahora el enlace de voz Bluetooth, así que el sonido llega de él y no del micrófono del propio teléfono.
- Un micrófono elegido que se desconecta y vuelve, o que se lleva una llamada, se vuelve a pedir.
- Las reglas que empiezan con un dispositivo Bluetooth no funcionaban en un teléfono real, porque la app no recibía los eventos de conexión y desconexión. Ahora sí, y un dispositivo con dos tipos de enlace cuenta una sola vez.

#### Un teléfono lleno

- Mover a la papelera, eliminar definitivamente, cambiar el nombre, marcar como favorita y editar marcadores en un teléfono lleno dicen que no hay espacio en lugar de hacer fallar la app.
- Abrir la app con el almacenamiento lleno o dañado ya no la hace fallar mientras limpia la papelera antigua. Una lista que no se pudo leer muestra que el almacenamiento está lleno en lugar de verse vacía, y la lista y otras vistas en directo lo vuelven a intentar.
- La reproducción ya no hace fallar la app cuando no se puede guardar la posición de escucha.
- Guardar una regla, un ajuste, el patrón de nombre de archivo o una opción de sonido, y añadir o quitar una palabra del diccionario, dicen que no hay espacio y mantienen la página abierta en lugar de fallar. La página de la regla solo se cierra cuando la regla se ha escrito.
- La corrección de una palabra se conserva aunque el diccionario no pueda aprenderla.
- Cuando se mueven a la papelera, se bloquean o se borran varias grabaciones a la vez, la que falla ya no detiene a las demás. Una escritura fallida al bloquear ya no deja otras grabaciones sin bloquear ni sus nombres en las notificaciones.
- Una grabación desde el widget o el ajuste rápido ya no se rechaza por falta de espacio a causa de lo que dejó una importación, una transcripción o una transferencia de modelo interrumpida: antes se limpia. También se limpia cuando un guardado no encuentra espacio.

#### Archivos de trabajo y tareas largas

- Los archivos de trabajo de restaurar, editar, unir, importar, la transcripción rápida, la transcripción en el teléfono y el envío de sonido al ordenador de casa ya no están en la caché que Android vacía cuando falta espacio. Así, una grabación ya no puede salir con parte de su sonido perdido, y una restauración no puede dar por buena una que perdió su sonido.
- Empezar otra tarea larga ya no elimina la carpeta en la que todavía está escribiendo una importación en curso, o una importación hecha por una regla.
- La notificación de "trabajando" ya no se queda pegada después de terminar el trabajo, con un botón Cancelar que no la quita.
- Una segunda tarea larga ya no puede ejecutarse junto a la primera y compartir su barra de progreso y su botón Cancelar.
- Las transcripciones que el teléfono puso en cola por sí solo para el momento de la carga ya no siguen gastando batería después de desenchufarlo.
- Cuando se acaba el tiempo diario de Android para tareas largas, el servicio se detiene solo, así que Android ya no cierra la app por dejarlo en marcha, y la notificación de progreso no vuelve.

#### Papelera, eliminación y copias

- Un reloj del teléfono que salta hacia delante ya no vacía la papelera de golpe. Una grabación solo se borra después de encontrarla caducada dos veces, con tres días de diferencia, así que permanece unos tres días más.
- Eliminar definitivamente una sola grabación se pregunta con palabras para una.
- Las preguntas de la papelera y de eliminación ya no prometen que se eliminará una copia de seguridad cuando se conserva porque otro teléfono la gestiona. Sin ninguna copia de seguridad activada, no dicen que se eliminará una, y avisan de que volver a activar la misma copia puede eliminar de ella esas grabaciones.
- "Cada grabación tiene una copia" se muestra solo cuando es verdad, contando las grabaciones bloqueadas que no tienen ninguna.

#### Edición y marcadores

- Añadir, eliminar o editar marcadores rápidamente, o antes de que se hubieran cargado, ya no borra otros marcadores y sus notas.
- Varios cortes, ocultaciones o deshacer seguidos se conservan todos.
- Dividir, guardar como nueva y unir usan las ediciones tal como están escritas, y dicen que fallaron si estas no se pueden leer, en lugar de crear una grabación sin los cortes o los pasajes ocultos.

#### Copia de seguridad y restauración

- La copia de seguridad automática, y la transcripción durante la carga, siguen funcionando después de reiniciar el teléfono o actualizar la app sin abrirla.
- Una grabación hecha desde el widget o el ajuste rápido sin abrir la app se copia poco después.
- Una restauración que activa la transcripción durante la carga la programa de inmediato.
- Escuchar una grabación ya no la marca como cambiada, así que no se vuelve a copiar por eso, ni en la copia de seguridad ni en otro sitio.
- Restaurar una copia de seguridad en un teléfono que ya tiene grabaciones propias ya no cambia el tipo de grabación elegido.
- Una restauración que se queda sin espacio deja el teléfono continuando con esa misma copia de seguridad, para que las grabaciones nuevas no se queden sin una, y lo dice.
- La explicación sobre el ordenador de otra persona aparece en la ventana de cifrado solo cuando un destino así pidió cifrado.
- Un certificado cambiado del ordenador de casa se muestra en su destino de copia de seguridad, con un botón para volver a conectar. Un permiso que falta para la red de casa ya no se comunica como que el ordenador no responde.

#### Transcripción y modelos

- Cancelar una transcripción ya no hace que fallen todas las demás en espera.
- Una transcripción cuyo archivo de sonido temporal desaparece ya no da vueltas para siempre. Falla, y se puede intentar de nuevo.
- Cancelar surte efecto también durante tramos largos en los que nadie habla.
- Un fragmento de sonido que no se puede leer ya no se trata como silencio, con sus palabras ausentes de la transcripción.
- Una transcripción muy larga solo se rinde después de que el motor se cierre tres veces sin avanzar entre una y otra, no tres veces en total.
- Volver a pedir un texto mientras todavía se está deteniendo tras Cancelar ya no se ignora, y cancelar justo cuando termina una transcripción ya no deja que se ejecute su resumen automático.
- Las grabaciones que esperan a que elijas un modelo se transcriben igualmente si entretanto se reconstruyó la pantalla.
- Un archivo de modelo descargado a medias o vacío ya no ocupa el lugar del modelo que funciona, y un archivo bueno no se rechaza porque su primer fragmento llegue muy pequeño.
- La ventana y la notificación de descarga nombran el modelo que se está trayendo (texto en vivo, búsqueda por significado o un archivo), no siempre el modelo de voz.
- La ventana de un mensaje de voz compartido dice que la transcripción se detuvo (también después de Cancelar en la notificación), y ofrece intentarlo de nuevo, en lugar de una barra de progreso sin fin. Cuando Android cerró la app y la ventana vuelve, lee el mensaje otra vez.

#### El ordenador de casa

- Un ordenador que está ocupado, lleno, con un fallo o que muestra un certificado cambiado (con el consejo de volver a conectar y el aviso de que alguien puede estar haciéndose pasar por él) se comunica como tal, y no como que no responde. Un archivo de sonido que no se puede leer en el teléfono ya no se achaca al ordenador.
- Emparejar con un código caducado, o sin el permiso para dispositivos cercanos, dice cuál de las dos cosas falla.
- Al obtener el modelo de voz, se dice cuándo el ordenador ya no conoce el teléfono, cambió su certificado o falta el permiso.
- En Android 17, las pantallas de transcripción, resumen, preguntas y modelo de voz, y un mensaje de voz compartido, piden el permiso para comunicarse con el ordenador, en lugar de simplemente fallar.
- Un hablante sin nombre se envía al ordenador y se escribe en los resúmenes en el idioma de la petición, hebreo o inglés, y no en el idioma de la pantalla.

#### Reglas y carpetas vigiladas

- Una grabación o una regla que no se puede leer ya no detiene todas las demás reglas. Se anota una vez en el diario de reglas.
- Una ejecución de las reglas que falla se vuelve a intentar más tarde. Un paso que falla porque el teléfono está lleno se vuelve a intentar y se escribe en el diario, y una regla cuyo guardado falló a medias con el disco lleno no puede ejecutarse después sobre todas las grabaciones antiguas.
- Una regla que transcribe o resume espera hasta tres días a un ordenador de casa que no puede aceptar el trabajo, pidiéndolo cada vez con menos frecuencia, en lugar de fallar tras unos pocos intentos rápidos. Los pasos en espera también se revisan después de reiniciar el teléfono.
- Los pasos que necesitan las palabras, como resumir, compartir, exportar el texto o enviarlo a una dirección, esperan hasta que las palabras existen.
- El diario de reglas dice por qué el ordenador de casa no hizo un paso.
- Una carpeta vigilada que no está disponible un momento o que muestra solo algunos de sus archivos ya no hace que todos cuenten como nuevos, se importen otra vez y vuelvan a ejecutar la regla. Un archivo no se importa una segunda vez cuando la regla falla justo después de importarlo.
- Un archivo vigilado que no se pudo tomar se vuelve a intentar, con intervalos cada vez mayores, hasta ocho veces, en lugar de marcarse como visto. El que no encontró espacio se importa cuando lo haya.
- Las palabras de una regla que representan la fecha o la hora se siguen rellenando después de cambiar el idioma de la app.

#### Widget

- Un widget añadido o redibujado durante una grabación conserva sus botones de detener, pausa y marcador en lugar de parecer inactivo, y su reloj continúa desde el momento correcto, también en pausa.
- Abrir la app redibuja el widget, así que sus palabras siguen un cambio de idioma.
- En el widget de dos filas, las palabras están debajo de los iconos y se encogen para caber en lugar de cortarse en un widget estrecho: Grabar y los tres tipos de grabación en reposo, Pausar, Continuar y Marcador mientras se graba.

#### Pantallas, giro del teléfono e idiomas

- Girar el teléfono, cambiar el idioma o que Android reconstruya la pantalla conserva la selección (sin las grabaciones que hayan desaparecido entretanto), el texto de búsqueda (sin que salte el teclado), los filtros, la posición en la lista, la oferta de poner nombre y archivar una grabación recién guardada y un reproductor abierto desde una notificación.
- Las ventanas abiertas y lo escrito en ellas también se mantienen: una pregunta, nombres, carpetas, etiquetas y hablantes, el texto de un marcador, ir a un momento, las palabras elegidas, una corrección de palabra con sus casillas, los menús de velocidad, salto, resumen y escritura, las confirmaciones de almacenamiento y las preguntas de la página Carpetas y etiquetas.
- Una clave de recuperación o un código de bloqueo nuevos en pantalla ya no se sustituyen por otros al girar el teléfono, y tu avance en esa ventana se conserva.
- Un nombre que es mayormente hebreo pero empieza con una palabra inglesa va de derecha a izquierda (y se queda en el mismo lado de la pantalla), un nombre sin letras (una fecha, un número de teléfono) va de izquierda a derecha, y los nombres de la grabación en curso y de la que se reproduce, y en la lista de lo enviado, van en su propia dirección.
- Con texto grande, los nombres de las pestañas y de las grabaciones ocupan dos líneas, y la onda del reproductor ocupa menos altura.
- El botón bajo un mensaje de problema está debajo de las palabras en lugar de apretarlas desde un lado.
- El enlace a la política de privacidad en Ajustes abre la política en el idioma de la app. En hebreo abría la inglesa.
- Poner nombre a un hablante también actualiza los resúmenes y textos escritos hechos en un idioma distinto al de la pantalla.

#### Compartir y archivos

- Compartir más de 200 grabaciones a la vez ya no cierra la app. Dice que se pueden compartir hasta 200 y sugiere guardarlas en una carpeta, y en las ventanas de exportación de audio y de transcripción el botón de compartir está desactivado con el motivo encima. Guardar sigue funcionando. Si Android rechaza un envío para compartir, se muestra un mensaje.
- Cuando compartes desde Hed, la lista ya no ofrece volver a importar el archivo en Hed ni transcribirlo con Hed.
- Un archivo de Hed que otro programa creó o cambió ya no puede llegar bloqueado, cerrado o ya en la papelera.
- Incorporar una copia M4A o WAV de Hed cambiada fuera de la app ya no deja dentro la descripción antigua, lo que hacía que cada segunda copia de la grabación nueva fallara su comprobación.
- Un MP3 que Hed creó y otro programa volvió a etiquetar, también en el formato antiguo ID3 2.3, se reconoce y sus detalles se leen correctamente.

#### Lectores de pantalla

- El reloj del reproductor lee la hora, y no solo que se puede tocar para ir a un momento. El botón de velocidad dice la velocidad actual.
- En la pantalla de inicio de la app, el botón para volver a la grabación lee el tiempo transcurrido, la barra de grabación en curso lee lo que contiene, los botones redondos de grabar se anuncian como botones y el widget dice cuándo la grabación está en pausa.
- Los botones que se parecen dicen sobre qué actúan: deshacer una edición, editar o eliminar un marcador (por su texto y momento), deshacer en el diario de reglas (por regla y hora), aceptar o rechazar una tarea, restaurar o eliminar en la papelera. Los botones de reproducción de grabaciones sin nombre dicen su fecha y hora.
- Cada entrada del diario de reglas se lee como un solo elemento, con su botón de deshacer aparte.
- Una clave de recuperación o un código de bloqueo nuevos se leen letra por letra, con una pausa entre grupos.
- Las filas que se despliegan dicen si están abiertas, como las licencias, más opciones de exportación y los meses, y los encabezados se marcan como encabezados, entre ellos el tipo de grabación en la pantalla de grabación.
- Las opciones únicas se anuncian como tales con su estado: tipos de grabación, orden, listas de carpetas, formatos de exportación de audio y transcripciones, duraciones de la escucha hacia atrás, los botones de la página de tareas y los botones, dispositivos y direcciones del editor de reglas. El menú del micrófono dice cuál está en uso, y los días de la semana se leen con su nombre completo.
- Las filas que se pueden pulsar se anuncian como botones: marcadores, grabaciones y su ventana de ordenación, carpetas y etiquetas, nombres de hablantes, tarjetas de reglas, filas de almacenamiento, textos escritos y líneas de resumen, pasajes citados en las respuestas y la línea que dice que se guardó una grabación, que además es más alta.
- Los elementos de la comprobación de preparación que requieren atención tienen un signo de advertencia, no solo otro color, y se leen como que requieren atención.
- Un párrafo de la transcripción dice cuándo se cortaron palabras en él, cuándo se ocultan al compartir o pueden estar mal. La barra de acciones para las palabras elegidas es una parte propia de la pantalla.
- Se avisa cuando algo aparece por sí solo: la revisión de la copia de seguridad antes de restaurar, una clave o un código incorrectos, un fallo del texto en vivo, que el texto de un mensaje de voz compartido está listo o que no se encontró ninguna voz.

### Privacidad y seguridad

- La biblioteca de IA en el dispositivo volvió de ONNX Runtime 1.32.0 a 1.28.0, así que la app ya no contiene el código de telemetría de Microsoft. En la 0.12.0 se había quitado la parte que lo inicia, y no se vio ninguna conexión suya.
- La app no declara ningún permiso nuevo. Los permisos de red se usan ahora también para la transferencia, y la app solo acepta conexiones mientras la pantalla de transferencia está abierta.
- Los marcadores dentro de pasajes ocultos ya no pasan a una grabación creada al dividir, unir o guardar como nueva.
- Una grabación nueva creada a partir de una con un pasaje oculto ya no toma como nombre el título que le dio el resumen.
- Un pasaje oculto que llega al final de una grabación cubre también el último trozo de sonido y palabras.
- La lista de envíos registra un envío solo después de que el ordenador respondió como el emparejado, y nada cuando falta el permiso y nada salió del teléfono. Cada grabación que descarga un ordenador se anota antes de que salga su primer byte.
- La cola de espera de textos contiene solo identificadores de grabaciones y ninguna palabra, los mensajes de "Transcribir sin guardar" nunca se escriben en ella, y una petición se descarta si entretanto su grabación se movió a la papelera o se bloqueó.
- La política de privacidad, en todos sus idiomas, dice ahora que la segunda copia en `Recordings/Hed` contiene el sonido original y el texto completo, así que los pasajes que cortaste u ocultaste se pueden seguir oyendo y leyendo allí.
- Describe la transferencia con un ordenador y el archivo con todo dentro: sin cifrar, con los pasajes cortados y con fecha, hora, zona horaria y pausas, nunca con los pasajes ocultos ni datos de voz, y permaneciendo donde se guardó aunque elimines la grabación.
- Describe la eliminación del audio tras una copia de seguridad comprobada: la segunda copia se va con él, la grabación se queda en la papelera hasta que la elimines, se añade un archivo pequeño a la copia de seguridad y las copias de las que Hed ya no lleva la cuenta se quedan.
- Nombra los dos casos en los que eliminar en el teléfono no elimina de una copia de seguridad: otro teléfono la gestiona (hasta que elijas continuar esa copia desde este teléfono), u otro teléfono quitó ese audio de sí mismo. Y que la papelera conserva una grabación al menos 30 días.
- Ahora explica permisos que la app ya tenía: el estado de la red, iniciarse después de un reinicio o una actualización, trabajar en segundo plano y la vibración.

### Por dentro

- La transferencia es un pequeño servidor HTTPS dentro de la app, en el único lugar que abre conexiones de red y ahora también el único que escucha. Escucha en el puerto 8765 o en uno al azar, limita cuántas conexiones están abiertas, lo grande y lenta que puede ser una petición y cuánto tiempo puede pasar sin que nada avance, y envía cabeceras de seguridad de navegador estrictas y una política de seguridad de contenido. Las descargas son enlaces normales que se abren en una pestaña nueva.
- Los nombres de los archivos entrantes se limpian, y se ejecuta una sola transferencia de datos a la vez.
- Se rechaza una descripción de un archivo entrante que mida más de 32 MiB o más que el propio archivo, los títulos se recortan a 200 caracteres y se limpian de caracteres de control, se elimina una descripción ilegible de otro programa y se limpian los archivos recibidos a medias.
- La grabadora cambia su estado en un solo hilo, lo que cierra las carreras entre guardar, empezar y detener. Un guardado que sobrevive al servicio se muestra como guardándose y no se recoge una segunda vez.
- Los eventos de Bluetooth tienen su propio receptor, los textos en espera tienen su propio trabajo para el momento de la carga y los restos se limpian cuando se inicia la app.
- La base de datos de la biblioteca pasó de la versión 6 a la 7. Una grabación sin su audio se marca en `away.json`, con la huella, el tamaño y los destinos de copia de seguridad del audio, y no se vuelve a hacer una segunda copia para ella. Las carpetas inteligentes se guardan en `smart.json`, donde un archivo dañado se aparta y no se sobrescribe, y los campos desconocidos se conservan.
- Los avisos de terceros coinciden con lo que contiene ONNX Runtime 1.28.0.
- Las compilaciones de publicación salen iguales de una compilación a otra, como preparación para F-Droid. La compilación de publicación se reduce pero ya no se optimiza, y el paquete de la app no se divide por idioma.
- Los módulos de código están agrupados en las carpetas `core/` y `features/`, con los mismos nombres.

### El servidor del ordenador de casa

- Después de responder que está ocupado o que no tiene espacio, el servidor recibe el resto de la subida, así que el teléfono recibe la respuesta en lugar de una conexión rota.


Android 12 o posterior, ARM de 64 bits. Se instala encima de la 0.12.0 y conserva tus grabaciones.

Problema conocido, también en la 0.12.0: si el teléfono se apaga de repente, puede quedar una copia de más en `Recordings/Hed`, y eliminar o bloquear la grabación no la quita. Después de eso, mira en la carpeta cuando elimines o bloquees algo privado.

Problema conocido: cuando un destino de copia de seguridad está activado y otro está desactivado o quitado, la pregunta al eliminar puede seguir diciendo que se eliminará la copia de seguridad, mientras que la copia de ese otro lugar se queda.

Aún sin comprobar: la mayor parte de lo nuevo se probó solo en un emulador (en un teléfono real: la actualización sobre la 0.12.0, la transferencia con un ordenador y el widget). Tampoco se comprobaron: teléfonos plegables, micrófonos Bluetooth y USB, reglas de Bluetooth, envío por Bluetooth, TalkBack, restaurar una copia de seguridad en un teléfono real, servicios Nextcloud y S3 reales, y los idiomas nuevos por personas que los hablan. Estas correcciones no se probaron ni siquiera en un emulador: Android vaciando su caché durante una tarea larga, marcadores tocados en rápida sucesión y la papelera después de que salte el reloj. Si algo sale mal, abre un [issue](https://github.com/solvaris-studio/hed-recorder/issues), sin grabaciones ni transcripciones.

## 0.12.0

La primera beta pública.

**Guarda otra copia de las grabaciones que no puedes permitirte perder.** Hed hace una por sí sola en `Recordings/Hed`, y puede mantener una copia de seguridad cifrada.

- Android 12 o posterior, ARM de 64 bits.
- Copia de seguridad cifrada en una carpeta, en tu propio ordenador o en un almacenamiento Nextcloud, WebDAV o S3 que elijas. Desactivada hasta que la actives.
- La transcripción necesita un modelo de 874 MB. Hed lo descarga cuando tocas, solo por Wi‑Fi.
- La parte que funciona en un ordenador de casa es experimental.

Aún sin comprobar: teléfonos plegables, micrófonos Bluetooth y USB, y una revisión completa de escucha con TalkBack. Si algo sale mal, abre un [issue](https://github.com/solvaris-studio/hed-recorder/issues), sin grabaciones ni transcripciones.
