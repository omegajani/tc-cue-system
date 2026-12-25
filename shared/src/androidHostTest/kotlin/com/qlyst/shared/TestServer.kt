package com.qlyst.shared

internal actual fun testServer(): String? = System.getenv("QLYST_TEST_SERVER")
