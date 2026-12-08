# DOOM para Android

Port del código `linuxdoom-1.10` de este repositorio. No usa librerías externas.

## Sacar el APK

1. Sube estos cambios a GitHub.
2. Entra en la pestaña **Actions** → **Android APK** (en un fork hay que activar
   los workflows la primera vez).
3. Cuando termine, descarga `doom-android-apk` y dentro está `app-debug.apk`.

Con Android Studio también vale: abre la carpeta `android/`.

Cada compilación de GitHub firma con una clave de pruebas distinta: para instalar
una versión nueva hay que desinstalar la anterior (se pierden las partidas).

## Jugar

El APK no incluye los datos del juego. Copia tu `.wad` al teléfono, abre la app
y pulsa **Elegir archivo WAD**. El `DOOM1.WAD` shareware sirve.

## Controles táctiles

| Zona | Acción |
|---|---|
| Mitad izquierda (arrastrar) | Caminar y moverse de lado; a fondo, correr |
| Resto de la pantalla (arrastrar) | Girar |
| FUEGO (se puede arrastrar para apuntar) | Disparar |
| USAR | Abrir puertas e interruptores |
| ARMA - / ARMA + | Cambiar de arma |
| MAPA, MENU | Mapa y menú |

En los menús salen flechas, OK y ATRAS. También funciona con mando y teclado.

## Limitaciones

- Solo un jugador (sin red).
- La música usa un sintetizador sencillo, no suena como una tarjeta AdLib o MIDI.
- No carga mods PWAD.
