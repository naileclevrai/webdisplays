/*
 * Copyright (C) 2018 BARBOTIN Nicolas
 */

package net.montoyo.wd.block;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.BlockHitResult;
import net.montoyo.wd.WebDisplays;
import net.montoyo.wd.config.CommonConfig;
import net.montoyo.wd.core.DefaultUpgrade;
import net.montoyo.wd.core.IUpgrade;
import net.montoyo.wd.core.ScreenRights;
import net.montoyo.wd.data.SetURLData;
import net.montoyo.wd.entity.ScreenData;
import net.montoyo.wd.entity.ScreenBlockEntity;
import net.montoyo.wd.item.ItemLaserPointer;
import net.montoyo.wd.utilities.*;
import net.montoyo.wd.utilities.math.Vector2i;
import net.montoyo.wd.utilities.math.Vector3f;
import net.montoyo.wd.utilities.math.Vector3i;
import net.montoyo.wd.utilities.data.BlockSide;
import net.montoyo.wd.utilities.data.ScreenPieceType;
import net.montoyo.wd.utilities.serialization.Util;
import org.jetbrains.annotations.NotNull;

public class ScreenBlock extends BaseEntityBlock {
    public static final BooleanProperty hasTE = BooleanProperty.create("haste");
    public static final BooleanProperty emitting = BooleanProperty.create("emitting");
    public static final net.minecraft.world.level.block.state.properties.EnumProperty<ScreenPieceType> piece = ScreenPieceType.PROPERTY;
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    private static final Property<?>[] properties = new Property<?>[]{hasTE, emitting, piece, FACING};

    public ScreenBlock(Properties properties) {
        super(properties.strength(1.5f, 10.f));
        this.registerDefaultState(this.defaultBlockState()
                .setValue(hasTE, false)
                .setValue(emitting, false)
                .setValue(piece, ScreenPieceType.FULL)
                .setValue(FACING, Direction.NORTH));
    }

    /** Panneaux plats (ex. LED Panel 2) : pas d'escalier diagonal ni de coins courbes. */
    public boolean isFlatPanel() {
        return false;
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        BlockState state = defaultBlockState();
        return state.setValue(piece, ScreenPieceType.FULL)
                .setValue(FACING, ctx.getHorizontalDirection().getOpposite());
    }

    @Override
    public void onRemove(BlockState p_60515_, Level p_60516_, BlockPos p_60517_, BlockState p_60518_, boolean p_60519_) {
        // TODO: make this also get called on client?
        if (p_60518_.getBlock() == p_60515_.getBlock()) return;

        for (BlockSide value : BlockSide.values()) {
            Vector3i vec = new Vector3i(p_60517_.getX(), p_60517_.getY(), p_60517_.getZ());
            if (CommonConfig.Screen.keepShapeOnChange) {
                vec = ScreenShape.findConnectedScreenEntity(p_60516_, p_60517_, value, CommonConfig.Screen.maxScreenSizeX, CommonConfig.Screen.maxScreenSizeY);
                if (vec == null)
                    continue;
            } else {
                Multiblock.findOrigin(p_60516_, vec, value, null);
            }
            BlockPos bp = new BlockPos(vec.x, vec.y, vec.z);
            if (!bp.equals(p_60517_)) {
                p_60516_.removeBlockEntity(bp);
                p_60516_.setBlock(
                        bp, p_60516_.getBlockState(bp).setValue(hasTE, false),
                        11
                );
            }
        }

        super.onRemove(p_60515_, p_60516_, p_60517_, p_60518_, p_60519_);
    }

    @Override
    public InteractionResult use(BlockState state, Level world, BlockPos position, Player player, InteractionHand hand, BlockHitResult hit) {
        ItemStack heldItem = player.getItemInHand(hand);
        boolean isUpgrade = false;
        if (heldItem.isEmpty())
            heldItem = null; //Easier to work with
        else if (!(isUpgrade = heldItem.getItem() instanceof IUpgrade))
            return InteractionResult.FAIL;
        else if (heldItem.getItem() instanceof ItemLaserPointer)
            return InteractionResult.FAIL; // laser pointer already handles stuff

        // handling the off hand leads to double clicking
        if (!isUpgrade && hand == InteractionHand.OFF_HAND)
            return InteractionResult.FAIL;

        if (world.isClientSide)
            return InteractionResult.FAIL;

        boolean sneaking = player.isShiftKeyDown();
        BlockSide side = BlockSide.values()[hit.getDirection().ordinal()];

        Vector3i shapePos = new Vector3i(position);
        Vector3i tePos = null;
        ScreenShape.Bounds bounds = null;
        if (CommonConfig.Screen.keepShapeOnChange) {
            bounds = ScreenShape.computeBoundsFrom(world, position, side, CommonConfig.Screen.maxScreenSizeX, CommonConfig.Screen.maxScreenSizeY);
            if (bounds != null) {
                shapePos.addMul(side.right, bounds.minX);
                shapePos.addMul(side.up, bounds.minY);
            }
            tePos = ScreenShape.findConnectedScreenEntity(world, position, side, CommonConfig.Screen.maxScreenSizeX, CommonConfig.Screen.maxScreenSizeY);
            if (tePos == null)
                tePos = new Vector3i(position);
        } else {
            Multiblock.findOrigin(world, shapePos, side, null);
            tePos = shapePos;
        }
        ScreenBlockEntity te = (ScreenBlockEntity) world.getBlockEntity(tePos.toBlock());

        if (te != null && te.getScreen(side) != null) {
            ScreenData scr = te.getScreen(side);

            if (sneaking) { //Right Click
                if ((scr.rightsFor(player) & ScreenRights.CHANGE_URL) == 0)
                    Util.toast(player, "restrictions");
                else
                    (new SetURLData(tePos, scr.side, scr.url)).sendTo((ServerPlayer) player);

                return InteractionResult.SUCCESS;
            } else if (heldItem != null) {
                if (!te.hasUpgrade(side, heldItem)) {
                    if ((scr.rightsFor(player) & ScreenRights.MANAGE_UPGRADES) == 0) {
                        Util.toast(player, "restrictions");
                        return InteractionResult.CONSUME;
                    }

                    if (te.addUpgrade(side, heldItem, player, false)) {
                        if (!player.isCreative())
                            heldItem.shrink(1);

                        Util.toast(player, ChatFormatting.AQUA, "upgradeOk");
                        if (player instanceof ServerPlayer)
                            WebDisplays.INSTANCE.criterionUpgradeScreen.trigger(((ServerPlayer) player).getAdvancements());
                    } else
                        Util.toast(player, "upgradeError");

                    return InteractionResult.CONSUME;
                }
            } else {
                if ((scr.rightsFor(player) & ScreenRights.INTERACT) == 0) {
                    Util.toast(player, "restrictions");
                    return InteractionResult.CONSUME;
                }

                Vector2i tmp = new Vector2i();

                float hitX = ((float) hit.getLocation().x) - (float) shapePos.x;
                float hitY = ((float) hit.getLocation().y) - (float) shapePos.y;
                float hitZ = ((float) hit.getLocation().z) - (float) shapePos.z;

                if (hit2pixels(side, world, shapePos.toBlock(), tePos.toBlock(), scr, hitX, hitY, hitZ, tmp))
                    te.click(side, tmp);
                return InteractionResult.CONSUME;
            }
        }
//        else if(sneaking) {
//            Util.toast(player, "turnOn");
//            return InteractionResult.SUCCESS;
//        }

        Vector2i size;
        if (CommonConfig.Screen.keepShapeOnChange) {
            if (bounds != null)
                size = bounds.size();
            else
                size = new Vector2i(0, 0);
        } else {
            size = Multiblock.measure(world, shapePos, side);
        }

        if (te == null || te.getScreen(side) == null) {
            // Round 360 : jamais auto ici — uniquement via GUI (mode Rond 360 + Origin)
            if (net.montoyo.wd.utilities.link.DiagonalStaircaseHelper.tryActivate(world, position, side, player))
                return InteractionResult.SUCCESS;
        }

        if (size.x < 2 && size.y < 2) {
            Util.toast(player, "tooSmall");
            return InteractionResult.SUCCESS;
        }

        if (size.x > CommonConfig.Screen.maxScreenSizeX || size.y > CommonConfig.Screen.maxScreenSizeY) {
            Util.toast(player, "tooBig", CommonConfig.Screen.maxScreenSizeX, CommonConfig.Screen.maxScreenSizeY);
            return InteractionResult.SUCCESS;
        }

        // Skip multiblock validity checks to allow arbitrary shapes

        boolean created = false;
        Log.info("Player %s (UUID %s) created a screen at %s of size %dx%d", player.getName(), player.getGameProfile().getId().toString(), shapePos.toString(), size.x, size.y);

        if (te == null) {
            BlockPos bp = tePos.toBlock();
            world.setBlockAndUpdate(bp, world.getBlockState(bp).setValue(hasTE, true));
            te = (ScreenBlockEntity) world.getBlockEntity(bp);
            created = true;
        }

        te.addScreen(side, size, null, player, true);
        return InteractionResult.SUCCESS;
    }

    @Override
    public void neighborChanged(BlockState state, Level world, BlockPos pos, Block block, BlockPos source,
                                boolean isMoving) {
        if (block != this && !world.isClientSide && !state.getValue(emitting)) {
            for (BlockSide side : BlockSide.values()) {
                Vector3i vec = new Vector3i(pos);
                Multiblock.findOrigin(world, vec, side, null);

                ScreenBlockEntity tes = (ScreenBlockEntity) world.getBlockEntity(vec.toBlock());
                if (tes != null && tes.hasUpgrade(side, DefaultUpgrade.REDINPUT)) {
                    Direction facing = Direction.from2DDataValue(side.reverse().ordinal()); //Opposite face
                    vec.sub(pos.getX(), pos.getY(), pos.getZ()).neg();
//                    tes.updateJSRedstone(side, new Vector2i(vec.dot(side.right), vec.dot(side.up)), world.getSignal(pos, facing));
                }
            }
        }
    }
    
    public static boolean hit2pixels(BlockSide side, BlockGetter level, BlockPos origin, BlockPos seed, ScreenData scr, float hitX, float hitY, float hitZ, Vector2i dst) {
        if(side.right.x < 0)
            hitX -= 1.f;

        if(side.right.z < 0 || side == BlockSide.TOP || side == BlockSide.BOTTOM)
            hitZ -= 1.f;

        Vector3f rel = new Vector3f(hitX, hitY, hitZ);

        // Barres liées 1×N : pas de marge 2/16 (sinon zone cliquable trop petite / absente)
        boolean thinLinked = scr.isLinked() && scr.size.x <= 1;
        float margin = thinLinked ? 0.f : 2.f / 16.f;
        float cx = rel.dot(side.right.toFloat()) - margin;
        float cy = rel.dot(side.up.toFloat()) - margin;
        float sw = ((float) scr.size.x) - (thinLinked ? 0.f : 4.f / 16.f);
        float sh = ((float) scr.size.y) - (thinLinked ? 0.f : 4.f / 16.f);
        if (sw < 0.01f) sw = Math.max(0.01f, (float) scr.size.x);
        if (sh < 0.01f) sh = Math.max(0.01f, (float) scr.size.y);

        cx /= sw;
        cy /= sh;

        if (cx >= 0.f && cx <= 1.0 && cy >= 0.f && cy <= 1.f) {
            float localX = cx * scr.size.x;
            float localY = cy * scr.size.y;
            ScreenShape.Data shape = ScreenShape.compute(level, origin, side, scr.size, scr.shapeMode, seed);
            if (!ScreenShape.isInside(shape, scr.shapeMode, localX, localY))
                return false;

            if (side != BlockSide.BOTTOM)
                cy = 1.f - cy;

            // Aligne les clics sur BrowserTextureUv (axe right = gauche visuelle).
            cx = 1.f - cx;

            switch (scr.rotation) {
                case ROT_90:
                    cy = 1.0f - cy;
                    break;

                case ROT_180:
                    cx = 1.0f - cx;
                    cy = 1.0f - cy;
                    break;

                case ROT_270:
                    cx = 1.0f - cx;
                    break;
            }

            cx *= (float) scr.resolution.x;
            cy *= (float) scr.resolution.y;

            if (scr.rotation.isVertical) {
                dst.x = (int) cy;
                dst.y = (int) cx;
            } else {
                dst.x = (int) cx;
                dst.y = (int) cy;
            }

            return true;
        }

        return false;
    }

    /************************************************* DESTRUCTION HANDLING *************************************************/

    private void onDestroy(Level world, BlockPos pos, Player ply) {
        if (!world.isClientSide) {
            Vector3i bp = new Vector3i(pos);
            Multiblock.BlockOverride override = new Multiblock.BlockOverride(bp, Multiblock.OverrideAction.SIMULATE);

            for (BlockSide bs : BlockSide.values())
                destroySide(world, bp.clone(), bs, override, ply);
        }
    }

    private void destroySide(Level world, Vector3i pos, BlockSide side, Multiblock.BlockOverride override, Player
            source) {
        Multiblock.findOrigin(world, pos, side, override);
        BlockPos bp = pos.toBlock();
        BlockEntity te = world.getBlockEntity(bp);

        if (te instanceof ScreenBlockEntity) {
            ((ScreenBlockEntity) te).onDestroy(source);
            world.removeBlockEntity(bp);
            world.setBlock(bp, world.getBlockState(bp).setValue(hasTE, false), Block.UPDATE_ALL_IMMEDIATE); //Destroy tile entity.
        }
    }

    @Override
    public boolean onDestroyedByPlayer(BlockState state, Level level, BlockPos pos, Player player,
                                       boolean willHarvest, FluidState fluid) {
        onDestroy(level, pos, player);
        return super.onDestroyedByPlayer(state, level, pos, player, willHarvest, fluid);
    }

    @Override
    public void setPlacedBy(Level world, @NotNull BlockPos pos, @NotNull BlockState
            state, @org.jetbrains.annotations.Nullable LivingEntity whoDidThisShit, @NotNull ItemStack stack) {
        if (world.isClientSide)
            return;

        // Pas d'auto-round à la pose : ça cassait les constructions en cours.
        // Le cylindre se crée seulement quand l'Origin valide le mode Rond 360 dans la GUI.

        if (CommonConfig.Screen.keepShapeOnChange) {
            for (BlockSide bs : BlockSide.values()) {
                Vector3i tePos = ScreenShape.findConnectedScreenEntity(world, pos, bs, CommonConfig.Screen.maxScreenSizeX, CommonConfig.Screen.maxScreenSizeY);
                if (tePos == null)
                    continue;
                BlockPos originPos = tePos.toBlock();
                BlockEntity te = world.getBlockEntity(originPos);
                if (!(te instanceof ScreenBlockEntity screenEntity))
                    continue;

                ScreenData scr = screenEntity.getScreen(bs);
                if (scr == null)
                    continue;

                ScreenShape.Bounds bounds = ScreenShape.computeBoundsFrom(world, originPos, bs, CommonConfig.Screen.maxScreenSizeX, CommonConfig.Screen.maxScreenSizeY);
                if (bounds == null)
                    continue;

                Vector2i boundsSize = bounds.size();
                boundsSize.x = Math.max(boundsSize.x, scr.size.x);
                boundsSize.y = Math.max(boundsSize.y, scr.size.y);

                if (boundsSize.x != scr.size.x || boundsSize.y != scr.size.y)
                    screenEntity.setSize(bs, boundsSize);
            }

            return;
        }

        Multiblock.BlockOverride override = new Multiblock.BlockOverride(new Vector3i(pos), Multiblock.OverrideAction.IGNORE);
        Vector3i[] neighbors = new Vector3i[6];

        neighbors[0] = new Vector3i(pos.getX() + 1, pos.getY(), pos.getZ());
        neighbors[1] = new Vector3i(pos.getX() - 1, pos.getY(), pos.getZ());
        neighbors[2] = new Vector3i(pos.getX(), pos.getY() + 1, pos.getZ());
        neighbors[3] = new Vector3i(pos.getX(), pos.getY() - 1, pos.getZ());
        neighbors[4] = new Vector3i(pos.getX(), pos.getY(), pos.getZ() + 1);
        neighbors[5] = new Vector3i(pos.getX(), pos.getY(), pos.getZ() - 1);

        for (Vector3i neighbor : neighbors) {
            if (world.getBlockState(neighbor.toBlock()).getBlock() instanceof ScreenBlock) {
                for (BlockSide bs : BlockSide.values())
                    destroySide(world, neighbor.clone(), bs, override, (whoDidThisShit instanceof Player) ? ((Player) whoDidThisShit) : null);
            }
        }
    }

    /************************************************* STUFF THAT'S UNLIKELY TO BE TOUCHED BUT NEEDS TO BE HERE *************************************************/

    @Override
    public @NotNull PushReaction getPistonPushReaction(BlockState state) {
        return PushReaction.IGNORE;
    }

    @Override
    public int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return state.getValue(emitting) ? 15 : 0;
    }

    @Override
    public boolean isSignalSource(BlockState state) {
        return state.getValue(emitting);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return state.getValue(hasTE) ? new ScreenBlockEntity(pos, state) : null;
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(properties);
    }

    private boolean hasMinimumBlocks(Level world, BlockPos origin, BlockSide side, ScreenData scr) {
        ScreenShape.Data shape = ScreenShape.compute(world, origin, side, scr.size, scr.shapeMode, origin);
        int count = 0;
        for (boolean cell : shape.mask) {
            if (cell && ++count >= 2)
                return true;
        }
        return false;
    }
}
