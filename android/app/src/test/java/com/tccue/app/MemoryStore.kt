package com.tccue.app

class MemoryStore : Store {
    val values = mutableMapOf<String, Any>()
    override fun string(key: String) = values[key] as? String
    override fun bool(key: String) = values[key] as? Boolean
    override fun set(key: String, value: String?) {
        if (value == null) values.remove(key) else values[key] = value
    }
    override fun set(key: String, value: Boolean) { values[key] = value }
}
