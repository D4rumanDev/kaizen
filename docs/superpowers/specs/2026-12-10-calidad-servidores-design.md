# Calidad por fuente y servidor, y elección automática

Fecha: 2026-12-10 · Estado: aprobado por el usuario el 2026-12-10; ampliado ese día con «Optimización y refactorización»

## Qué y para qué
Medir la calidad que da cada pareja **fuente + servidor**, verla en Estadísticas de mejor a peor y usarla para elegir servidor automáticamente, **ajustada a la red**.

## Enfoques considerados
- **A. Aprender de cada reproducción (elegido).** Mide cada servidor de verdad, sin descargas ni esperas extra. Necesita uso previo.
- B. Comparar la velocidad actual con el bitrate de cada vídeo. Depende de un bitrate que puede no venir declarado y no ve que un servidor concreto vaya lento.
- C. Probar los servidores antes de cada capítulo. Añade espera y peticiones, con riesgo de bloqueo.

## Qué se guarda
Al cerrar una reproducción, por fuente + servidor y día: resolución (alto), velocidad estimada y si tuvo cortes.
- Solo cuenta si hubo imagen y se vieron al menos 60 s.
- «Con cortes»: 2 o más recargas, o 10 s o más esperando.
- Va en `ConnectionStats` (claves nuevas), así que caduca y se borra con el resto.

## Cómo se elige
Se miran los últimos 14 días, para que siga los cambios de la red. Una pareja **va bien** si tuvo cortes en menos de la mitad de sus reproducciones.

1. El servidor preferido en Ajustes, si lo hay (como hoy).
2. Las que van bien, de mayor a menor resolución. A igualdad, el recordado del anime y después la más rápida.
3. Las que no tienen datos, en el orden actual por fallos.
4. Las que tienen cortes.
5. Las que están fallando ahora.

- **Exploración:** si la mejor conocida no llega a 1080p, se prueba antes una sin datos. Sin esto, una de 720p que va bien impediría descubrir una de 1080p.
- Si un servidor ofrece varias calidades, en automático se toma la más alta sin preguntar.
- «Elegir servidor» sigue siendo manual y muestra la lista como hoy.
- Si el elegido falla, sale la lista, como hoy.

## Qué se ve
Nueva pestaña **Estadísticas › Calidad**, junto a «Tu actividad» y «Conexión»:
- Parejas fuente · servidor de mejor a peor: resolución, Mbps y «cortes en X de Y».
- Resumen por fuente y por servidor.
- Navegable con el mando. Si no hay datos, lo dice.

## Fuera de alcance
- Probar servidores antes de reproducir.
- Cambiar de servidor a mitad de un capítulo.
- Medir la calidad de imagen (compresión, reescalado): una resolución alta no garantiza buena imagen.
- Tocar el ajuste de calidad «Máxima» o el ajuste automático de los vídeos HLS.

## Optimización y refactorización
Pedido por el usuario. Alcance (interpretación a confirmar): el código que toca este cambio (estadísticas, elección de servidor, pantalla de Estadísticas), sin cambiar el comportamiento. Fuera de ese alcance, solo se anotan las propuestas.

Pedido por el usuario: **un fichero `.kt` por funcionalidad**.

## Comprobación
Prueba unitaria del orden de elección (pura, sin Android), `:app:testDebugUnitTest` y `:app:assembleTv`.
