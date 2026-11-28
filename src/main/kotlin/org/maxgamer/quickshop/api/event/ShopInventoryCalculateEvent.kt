package org.maxgamer.quickshop.api.event

import org.maxgamer.quickshop.api.shop.Shop

/**
 * @param shop  The shop that inventory has been calculated
 * @param space The inventory space (-1 if not get calculated)
 * @param stock The inventory stock (-1 if not get calculated)
 */
open class ShopInventoryCalculateEvent(open val shop: Shop, open val space: Int, open val stock: Int) : AbstractQSEvent() {
    override fun toString(): String = "ShopInventoryCalculateEvent(shop=$shop, space=$space, stock=$stock)"
}
