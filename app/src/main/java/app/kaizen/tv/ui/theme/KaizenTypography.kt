package app.kaizen.tv.ui.theme

import androidx.compose.ui.unit.sp

// Tamaños de letra de la interfaz que se repiten. TextNN es NN sp (como WhiteNN en KaizenColors, el número es el valor).
internal val Text12 = 12.sp
internal val Text13 = 13.sp
internal val Text14 = 14.sp
internal val Text15 = 15.sp
internal val Text16 = 16.sp
internal val Text17 = 17.sp
internal val Text18 = 18.sp
internal val Text20 = 20.sp
internal val Text22 = 22.sp
internal val Text24 = 24.sp

// Reproductor: proporciones de SmartTube (Leanback: botón secundario 48 dp, icono 32 dp, tiempos y subtítulo 16 sp, texto de botón
// 22 sp y título 34 sp en letra fina). El círculo (48 dp) está en PlayerButton.ROUND_DP porque lo usa el cálculo de los que caben.
internal val PlayerTitleText = 34.sp
internal val PlayerSubtitleText = Text16
internal val PlayerTimeText = Text16
internal val PlayerButtonText = 22.sp

// Altura de línea de los textos largos.
internal val Line26 = 26.sp

// Sistema de diseño de Kaizen (propuesta): título y capítulo de carátula, etiqueta de estado, títulos de sección y de ficha.
internal val PosterTitleText = Text14
internal val PosterSubtitleText = Text12
internal val BadgeText = 10.sp
internal val SectionTitleText = Text18
internal val PageTitleText = Text20
internal val DetailTitleText = Text24
internal val DescriptionText = Text14

// El número del parecido con AniList: el mayor tamaño de la escala, con su altura de línea.
internal val ResemblanceText = PlayerTitleText
internal val ResemblanceLine = 40.sp
// Sus restas: con la altura de línea del tema, cuatro filas y «Carátula igual» no caben en el marcador.
internal val DeductionLine = 18.sp
