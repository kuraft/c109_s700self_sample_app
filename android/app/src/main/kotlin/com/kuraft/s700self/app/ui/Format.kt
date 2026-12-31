package com.kuraft.s700self.app.ui

import com.kuraft.s700self.domain.money.Yen
import java.text.NumberFormat
import java.util.Locale

private val yenFormat = NumberFormat.getIntegerInstance(Locale.JAPAN)

fun Yen.display(): String = "${yenFormat.format(amount)}円"
