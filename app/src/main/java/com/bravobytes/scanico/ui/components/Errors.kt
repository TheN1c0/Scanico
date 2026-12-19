package com.bravobytes.scanico.ui.components

import android.system.ErrnoException
import android.system.OsConstants

/** El teléfono (o la carpeta elegida) se quedó sin espacio. Android lo informa en la causa del error. */
fun Throwable.isNoSpace(): Boolean =
    generateSequence(this) { it.cause }.take(10).any { it is ErrnoException && it.errno == OsConstants.ENOSPC }
