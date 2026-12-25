package com.qlyst.shared

import platform.Foundation.NSProcessInfo

internal actual fun testServer(): String? = NSProcessInfo.processInfo.environment["QLYST_TEST_SERVER"] as? String
