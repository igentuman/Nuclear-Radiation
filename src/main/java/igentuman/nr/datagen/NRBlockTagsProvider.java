package igentuman.nr.datagen;

import igentuman.nr.NuclearRadiation;
import igentuman.nr.radiation.source.Corium;
import igentuman.nr.registry.RadiationTags;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.PackOutput;
import net.minecraft.references.BlockIds;
import net.minecraft.references.BlockItemIds;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.common.data.BlockTagsProvider;

import java.util.concurrent.CompletableFuture;

public class NRBlockTagsProvider extends BlockTagsProvider {

    public NRBlockTagsProvider(PackOutput output,
                               CompletableFuture<HolderLookup.Provider> lookup) {
        super(output, lookup, NuclearRadiation.MODID);
    }

    @Override
    protected void addTags(HolderLookup.Provider provider) {

        tag(RadiationTags.BLOCK_HIGH)
                .addOptionalTag(cBlock("storage_blocks/plutonium"));

        tag(RadiationTags.BLOCK_MEDIUM)
                .addOptionalTag(cBlock("storage_blocks/thorium"));

        tag(RadiationTags.BLOCK_SHIELD_LIGHT)
                .add(BlockItemIds.DIRT.block(), BlockItemIds.SAND.block(), BlockItemIds.CLAY.block(), BlockItemIds.SOUL_SAND.block(),
                        BlockIds.WATER, BlockItemIds.ICE.block(), BlockItemIds.PACKED_ICE.block());

        tag(RadiationTags.BLOCK_SHIELD_MID)
                .add(BlockItemIds.STONE.block(), BlockItemIds.COBBLESTONE.block(), BlockItemIds.DEEPSLATE.block(),
                        BlockItemIds.LAPIS_BLOCK.block(), BlockItemIds.OBSIDIAN.block());

        tag(RadiationTags.BLOCK_SHIELD_HEAVY)
                .add(BlockItemIds.IRON_BLOCK.block(), BlockItemIds.GOLD_BLOCK.block(), BlockItemIds.NETHERITE_BLOCK.block());

        tag(RadiationTags.BLOCK_SHIELD_EXTRA_HEAVY)
                .addOptionalTag(cBlock("storage_blocks/lead"));

        tag(RadiationTags.BLOCK_SHIELD_EXTRA_HEAVY)
                .add(BlockItemIds.GOLD_BLOCK.block(), BlockItemIds.NETHERITE_BLOCK.block());

        tag(BlockTags.MINEABLE_WITH_PICKAXE).add(Corium.CORIUM_BLOCK.getKey());
        tag(BlockTags.NEEDS_IRON_TOOL).add(Corium.CORIUM_BLOCK.getKey());
        tag(cBlock("storage_blocks")).add(Corium.CORIUM_BLOCK.getKey());
        tag(cBlock("storage_blocks/corium")).add(Corium.CORIUM_BLOCK.getKey());
    }

    private static Identifier c(String path) {
        return Identifier.fromNamespaceAndPath("c", path);
    }

    private static TagKey<Block> cBlock(String path) {
        return TagKey.create(Registries.BLOCK, c(path));
    }
}
