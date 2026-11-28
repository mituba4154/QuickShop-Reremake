package org.maxgamer.quickshop.api.event

import java.util.UUID
import org.maxgamer.quickshop.api.shop.Shop

open class ShopOwnerNameGettingEvent(open val shop: Shop?, open val owner: UUID?, open var name: String?) : AbstractQSEvent()
