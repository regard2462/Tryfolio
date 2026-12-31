package app.tryfolio.market

// Hook for additional price sources: returns for a source key from engine/QuellenrangZusatz the
// source for the chain. None are hooked in.
object KursZusatz {
    fun quelle(schluessel: String, api: MarketApi): KursQuelle? = null
}
