package org.maxgamer.quickshop.api.integration

class InvalidIntegratedPluginClassException : IllegalArgumentException {
    constructor() : super()

    constructor(s: String?) : super(s)

    constructor(message: String?, cause: Throwable?) : super(message, cause)
}
