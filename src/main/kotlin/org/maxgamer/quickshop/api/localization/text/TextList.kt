package org.maxgamer.quickshop.api.localization.text

interface TextList {
    /**
     * Getting the text that use specify locale
     *
     * @param locale The minecraft locale code (like en_us)
     * @return The text
     */
    fun forLocale(locale: String): List<String>

    /**
     * Getting the text for player locale
     *
     * @return Getting the text for player locale
     */
    fun forLocale(): List<String>

    /**
     * Send text to the player
     */
    fun send()
}
