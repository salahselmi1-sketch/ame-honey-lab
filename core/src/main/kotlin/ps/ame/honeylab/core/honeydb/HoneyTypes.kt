package ps.ame.honeylab.core.honeydb

import ps.ame.honeylab.core.standards.HoneyScope

enum class HoneyCategory { BLOSSOM, HONEYDEW, BLEND }

/**
 * Seed entries for the honey-type database. Only identity information is seeded (names, botanical source,
 * regulatory category). Reference properties (colour, density, viscosity, moisture, spectra, pollen images…)
 * are intentionally EMPTY: they must be added by the user together with their scientific source.
 */
data class HoneyTypeSeed(
    val id: String,
    val nameEn: String,
    val nameAr: String,
    val botanicalSource: String,
    val category: HoneyCategory,
    val scopes: Set<HoneyScope>,
)

object HoneyTypesSeed {
    val types = listOf(
        HoneyTypeSeed("eucalyptus", "Eucalyptus honey", "عسل الكينا", "Eucalyptus spp.", HoneyCategory.BLOSSOM, setOf(HoneyScope.BLOSSOM, HoneyScope.EC_EXCEPTION_HIGH)),
        HoneyTypeSeed("citrus", "Citrus honey", "عسل الحمضيات", "Citrus spp.", HoneyCategory.BLOSSOM, setOf(HoneyScope.BLOSSOM, HoneyScope.SUCROSE_EXCEPTION_10)),
        HoneyTypeSeed("sidr", "Sidr honey", "عسل السدر", "Ziziphus spina-christi", HoneyCategory.BLOSSOM, setOf(HoneyScope.BLOSSOM)),
        HoneyTypeSeed("thyme", "Thyme honey", "عسل الزعتر", "Thymus spp. / Thymbra spp.", HoneyCategory.BLOSSOM, setOf(HoneyScope.BLOSSOM)),
        HoneyTypeSeed("clover", "Clover honey", "عسل البرسيم", "Trifolium spp. (alfalfa: Medicago sativa)", HoneyCategory.BLOSSOM, setOf(HoneyScope.BLOSSOM)),
        HoneyTypeSeed("sunflower", "Sunflower honey", "عسل عباد الشمس", "Helianthus annuus", HoneyCategory.BLOSSOM, setOf(HoneyScope.BLOSSOM)),
        HoneyTypeSeed("acacia", "Acacia (false acacia) honey", "عسل الأكاسيا", "Robinia pseudoacacia", HoneyCategory.BLOSSOM, setOf(HoneyScope.BLOSSOM, HoneyScope.SUCROSE_EXCEPTION_10)),
        HoneyTypeSeed("wildflower", "Wildflower honey", "عسل الأزهار البرية", "Mixed wild flora", HoneyCategory.BLOSSOM, setOf(HoneyScope.BLOSSOM)),
        HoneyTypeSeed("multifloral", "Multifloral honey", "عسل متعدد المصادر", "Multiple floral sources", HoneyCategory.BLOSSOM, setOf(HoneyScope.BLOSSOM)),
        HoneyTypeSeed("honeydew", "Honeydew honey", "عسل الندوة العسلية", "Plant secretions / insect excretions on plants", HoneyCategory.HONEYDEW, setOf(HoneyScope.HONEYDEW)),
    )
}
