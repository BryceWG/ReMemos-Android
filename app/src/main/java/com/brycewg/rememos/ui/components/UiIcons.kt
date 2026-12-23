package com.brycewg.rememos.ui.components

import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.*
import top.yukonga.miuix.kmp.symbol.VariableSymbol

/** Visibility icon mapping shared by editor, detail menu, batch visibility dialog and lists. */
fun visibilitySymbol(visibility: String): VariableSymbol = when (visibility.uppercase()) {
    "PUBLIC" -> MiuixIcons.Symbol.Show
    "PROTECTED" -> MiuixIcons.Symbol.Contacts
    else -> MiuixIcons.Symbol.Lock
}

/** Date-number icon used by every “回到今天” action (Th1…Th31 follow the day of month). */
fun todaySymbol(dayOfMonth: Int): VariableSymbol = when (dayOfMonth.coerceIn(1, 31)) {
    1 -> MiuixIcons.Symbol.Th1
    2 -> MiuixIcons.Symbol.Th2
    3 -> MiuixIcons.Symbol.Th3
    4 -> MiuixIcons.Symbol.Th4
    5 -> MiuixIcons.Symbol.Th5
    6 -> MiuixIcons.Symbol.Th6
    7 -> MiuixIcons.Symbol.Th7
    8 -> MiuixIcons.Symbol.Th8
    9 -> MiuixIcons.Symbol.Th9
    10 -> MiuixIcons.Symbol.Th10
    11 -> MiuixIcons.Symbol.Th11
    12 -> MiuixIcons.Symbol.Th12
    13 -> MiuixIcons.Symbol.Th13
    14 -> MiuixIcons.Symbol.Th14
    15 -> MiuixIcons.Symbol.Th15
    16 -> MiuixIcons.Symbol.Th16
    17 -> MiuixIcons.Symbol.Th17
    18 -> MiuixIcons.Symbol.Th18
    19 -> MiuixIcons.Symbol.Th19
    20 -> MiuixIcons.Symbol.Th20
    21 -> MiuixIcons.Symbol.Th21
    22 -> MiuixIcons.Symbol.Th22
    23 -> MiuixIcons.Symbol.Th23
    24 -> MiuixIcons.Symbol.Th24
    25 -> MiuixIcons.Symbol.Th25
    26 -> MiuixIcons.Symbol.Th26
    27 -> MiuixIcons.Symbol.Th27
    28 -> MiuixIcons.Symbol.Th28
    29 -> MiuixIcons.Symbol.Th29
    30 -> MiuixIcons.Symbol.Th30
    else -> MiuixIcons.Symbol.Th31
}
