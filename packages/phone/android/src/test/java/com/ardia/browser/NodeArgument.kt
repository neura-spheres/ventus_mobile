package com.ardia.browser

import java.io.File

private val quotes = Regex("(\\\\*)\"")

/** Java on Windows passes the quotes inside an argument on as they are, and the program it starts then drops them. */
internal fun nodeArgument(text: String): String =
    if (File.separatorChar == '\\') text.replace(quotes) { it.groupValues[1].repeat(2) + "\\\"" } else text
