# El Desfibrilador TV — iPhone FDT (PWA 1.0)

Adaptación de la edición Android FDT V9.8, sin Valdeluz Sénior. Independiente de la APK y de su mecanismo de actualizaciones. No necesita Mac, Xcode, certificado de Apple ni instalar una APK. Se instala como aplicación web desde Safari.

## Publicación inicial (una sola vez)

1. En GitHub, crea un repositorio **nuevo, público y vacío** con nombre `ElDesfibriladorTV-iPhone`. No marques Add README, .gitignore ni licencia. No utilices el repositorio `ElDesfibriladorTV` que contiene las APK de Android.
2. Descomprime este ZIP y abre PowerShell **dentro de la carpeta que contiene este README.md y pom.xml**. Si Git no está instalado, instala Git for Windows (https://git-scm.com/download/win).
3. Ejecuta los comandos de abajo. Git puede pedir iniciar sesión en tu navegador. No introduzcas las contraseñas de la firma Android.

```powershell
git init -b main
git add .
git status
git commit -m "Primera version PWA FDT"
git remote add origin https://github.com/mazamoranocabello/ElDesfibriladorTV-iPhone.git
git push -u origin main
```

Si Git pide identidad para el commit, usa tu nombre y tu correo de GitHub con `git config user.name "Tu nombre"` y `git config user.email "Tu correo de GitHub"`, y repite desde git commit. Si has elegido un nombre de repositorio diferente, modifica la URL del comando git remote.

4. En el repositorio, ve a **Settings → Pages → Build and deployment → Source → GitHub Actions**. Si el primer workflow falló porque Pages aún no estaba habilitado, no pasa nada.
5. En **Actions → Publicar PWA FDT → Run workflow → main → Run workflow**, lanza la publicación. Espera a que los dos trabajos (build, deploy) terminen en verde. Si Pages muestra una revisión de despliegue pendiente, entra en el workflow y revísala.
6. Abre desde Settings → Pages la URL del sitio publicado. Con los nombres anteriores debería ser:
   https://mazamoranocabello.github.io/ElDesfibriladorTV-iPhone/

El sitio puede tardar varios minutos en estar disponible. La URL anterior es la prevista, no estará operativa hasta publicar. No hace falta GitHub Release ni subir APK.

## Instalar en iPhone

Abre esa URL en Safari. Pulsa Compartir → Añadir a pantalla de inicio. Si aparece «Abrir como app web», actívalo y pulsa Añadir. Abre El Desfibrilador TV desde su icono.
Puedes compartir la URL con los padres una vez revisado el resultado. También funciona en un navegador de ordenador o Android.

## Datos y actualización

Google Sites sigue siendo la fuente de resúmenes (incluye jornada, pretemporada, MADCUP, Ávila, próximos torneos, rincón de Marco e Instagram). RFFM sigue siendo la fuente de la clasificación, evolución, goleadores, resultados FDT, resultados del próximo rival y previa. Se reutilizan los lectores Kotlin de Android; ahora se ejecutan en GitHub Actions (Java 17 y Maven) y escriben JSON en web/data. La página no llama directamente a fuentes que pueden bloquear peticiones CORS.

- Jobs programados cada dos horas, aproximadamente (GitHub puede retrasarlos o desactivar las ejecuciones programadas por inactividad).
- Al publicar contenido en Sites, puedes lanzar Run workflow manualmente para acelerar la sincronización.
- El botón Actualizar datos de la PWA vuelve a leer los últimos JSON publicados; no fuerza una consulta desde GitHub.
- Si una fuente no responde, se conserva la última consulta válida cuando existe. Los datos se marcan como guardados/incompletos. Si no existen datos, la app informa del error.
- El service worker guarda los archivos del menú y las consultas JSON que el dispositivo ya haya descargado. Los vídeos y fotografías necesitan conexión; no se descargan los vídeos.
- Los vídeos se muestran con el reproductor oficial incrustado de YouTube. iOS puede exigir pulsar reproducir, y el botón «Abrir en YouTube» sirve como alternativa si el vídeo impide la incrustación. La pantalla completa depende del reproductor de iOS.

### Privacidad

La PWA y sus JSON estarán accesibles públicamente. Incluyen contenido que ya se encuentra publicado en Google Sites y RFFM. Antes de compartir, revisa que fotos, nombres y vídeos sean adecuados para difusión pública y cuenten con los permisos correspondientes. Los vídeos ocultos/no listados de YouTube no son privados; cualquiera que tenga el enlace puede acceder. No uses esta edición pública para highlights individuales privados.

## Archivos

- `web/index.html`: interfaz adaptada de FDT V9.8.
- `web/pwa.js`: adaptación de llamadas Android a datos publicados y reproductor web.
- `web/manifest.webmanifest`, `web/sw.js`, iconos: instalación y caché PWA.
- `src/main/kotlin`: lectores originales y exportador PwaExport.
- `.github/workflows/publicar-pwa.yml`: sincronización y publicación.
- `pom.xml`: proyecto JVM, sin Gradle Android.

## Comprobar y mantener

- Tras publicar: comprueba el inicio, el último resumen, todas las secciones, las estadísticas y el vídeo, tanto en Safari como desde el icono instalado.
- Si faltan datos, revisa **Actions → última ejecución → Consultar Google Sites y RFFM** y las advertencias. El resumen de cada ejecución detalla las fuentes disponibles. No se inventan resultados.
- Para cambiar de temporada habrá que configurar las nuevas URLs y los identificadores RFFM en los lectores.
- Si modificas la interfaz, incrementa la versión de la caché CACHE de sw.js para que se renueven los archivos instalados. Las nuevas publicaciones web no dependen de la firma ni del versionCode de Android.
- Para volver a publicar código actualizado: git add ., git commit -m "Actualizacion PWA", git push.
- Si tienes Java 17 y Maven, puedes generar los datos en tu PC con `mvn compile exec:java` desde esta carpeta. Opcionalmente, con Python, sirve la web en local con `python -m http.server 8000 --directory web` y abre http://localhost:8000. Sin JSON generados, la interfaz mostrará avisos de falta de datos.
