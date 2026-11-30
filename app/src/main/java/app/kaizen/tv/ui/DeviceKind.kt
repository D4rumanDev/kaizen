package app.kaizen.tv.ui

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration

/**
 * ¿Es un equipo de televisión (Shield, BRAVIA…), con mando y foco? Falso en una tableta o un móvil, que se manejan con el dedo y no tienen un foco al que llevar la
 * pantalla al arrancar: allí el foco inicial en el menú lateral lo abriría y nada lo cerraría.
 */
internal fun isTelevision(context: Context): Boolean =
    (context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager)?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
