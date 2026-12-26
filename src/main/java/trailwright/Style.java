package trailwright;

/** The 15 looks. Block names are vanilla only, so they work beside any mod. */
public enum Style {
    VILLAGE("Village Lane", "dirt_path", "dirt_path dirt_path dirt_path coarse_dirt rooted_dirt", "coarse_dirt", "mud_brick_slab", "poppy dandelion oxeye_daisy", "oak", "cobblestone_slab"),
    PINE("Pine Walk", "podzol", "podzol coarse_dirt rooted_dirt", "podzol", "spruce_slab", "fern fern poppy", "spruce", "mossy_cobblestone_slab"),
    MOSSY("Mossy Stones", "mossy_cobblestone", "stone andesite mossy_cobblestone cobblestone", "mossy_stone_bricks", "mossy_cobblestone_slab", "fern azure_bluet", "oak", "mossy_cobblestone_slab"),
    GARDEN("Wild Garden", "moss_block", "moss_block dirt_path dirt_path coarse_dirt", "moss_block", "mossy_cobblestone_slab", "allium cornflower poppy azure_bluet", "azalea", "mossy_cobblestone_slab"),
    TIMBER("Timber Track", "oak_planks", "oak_planks spruce_planks stripped_oak_wood", "stripped_oak_wood", "oak_slab", "dandelion fern", "oak", "cobblestone_slab"),
    CLAY("Red Clay Road", "packed_mud", "granite terracotta packed_mud", "brown_terracotta", "granite_slab", "dead_bush poppy", "acacia", "granite_slab"),
    COBBLE("Cobble Street", "cobblestone", "cobblestone cobblestone stone_bricks andesite", "stone_bricks", "cobblestone_slab", "dandelion oxeye_daisy", "spruce", "stone_slab"),
    STEPS("Meadow Steps", "smooth_stone", "grass_block grass_block grass_block smooth_stone andesite", "grass_block", "smooth_stone_slab", "poppy cornflower oxeye_daisy short_grass", "birch", "stone_slab"),
    RUTS("Cart Ruts", "coarse_dirt", "dirt_path dirt_path coarse_dirt", "grass_block", "mud_brick_slab", "short_grass dandelion", "oak", "cobblestone_slab"),
    GRAND("Grand Avenue", "stone_bricks", "stone_bricks stone_bricks polished_andesite", "polished_deepslate", "stone_brick_slab", "allium pink_tulip", "dark_oak", "polished_andesite_slab"),
    SHORE("Seaside Planks", "spruce_planks", "spruce_planks spruce_planks stripped_spruce_wood", "stripped_spruce_log", "spruce_slab", "dead_bush short_grass", "spruce", "stone_slab"),
    CHERRY("Cherry Grove", "stripped_cherry_wood", "dirt_path stripped_cherry_wood", "pink_terracotta", "cherry_slab", "pink_tulip allium pink_petals[flower_amount=4]", "cherry", "andesite_slab"),
    GLOW("Enchanted Way", "moss_block", "moss_block dirt_path mossy_stone_bricks", "mossy_stone_bricks", "mossy_stone_brick_slab", "blue_orchid allium azure_bluet", "flowering_azalea", "mossy_stone_brick_slab"),
    SPOOKY("Spooky Hollow", "soul_soil", "soul_soil coarse_dirt blackstone", "blackstone", "blackstone_slab", "dead_bush", "pale_oak", "cobweb"),
    DESERT("Desert Ruins", "cut_sandstone", "sandstone smooth_sandstone cut_sandstone sand", "chiseled_sandstone", "sandstone_slab", "dead_bush", "birch", "sandstone_slab");

    final String label, icon, edge, slab, rock, wood, bush;
    final String[] main, flowers;

    Style(String label, String icon, String main, String edge, String slab, String flowers, String tree, String rock) {
        this.label = label;
        this.icon = icon;
        this.main = main.split(" ");
        this.edge = edge;
        this.slab = slab;
        this.flowers = flowers.split(" ");
        this.rock = rock;
        // "azalea" trees have leaves but no wood set of their own
        boolean azalea = tree.endsWith("azalea");
        this.wood = azalea ? "oak" : tree;
        this.bush = tree + "_leaves[persistent=true]";
    }

    String planks() { return wood + "_planks"; }
    String woodSlab() { return wood + "_slab"; }
    String fence() { return wood + "_fence"; }
    String lamp() { return this == SPOOKY ? "soul_lantern" : "lantern"; }
}
