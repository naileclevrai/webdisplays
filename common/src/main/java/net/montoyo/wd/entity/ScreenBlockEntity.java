/*
 * Copyright (C) 2019 BARBOTIN Nicolas
 */

package net.montoyo.wd.entity;

import com.cinemamod.mcef.MCEFBrowser;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.PacketDistributor;
import net.montoyo.wd.WebDisplays;
import net.montoyo.wd.block.ScreenBlock;
import net.montoyo.wd.client.ClientProxy;
import net.montoyo.wd.client.link.LinkedScreenGroup;
import net.montoyo.wd.config.CommonConfig;
import net.montoyo.wd.controls.builtin.ClickControl;
import net.montoyo.wd.core.DefaultUpgrade;
import net.montoyo.wd.core.IUpgrade;
import net.montoyo.wd.core.ScreenRights;
import net.montoyo.wd.data.ScreenConfigData;
import net.montoyo.wd.net.WDNetworkRegistry;
import net.montoyo.wd.net.client_bound.S2CMessageAddScreen;
import net.montoyo.wd.net.client_bound.S2CMessageScreenUpdate;
import net.montoyo.wd.registry.BlockRegistry;
import net.montoyo.wd.registry.ItemRegistry;
import net.montoyo.wd.registry.TileRegistry;
import net.montoyo.wd.utilities.Log;
import net.montoyo.wd.utilities.Multiblock;
import net.montoyo.wd.utilities.ScreenShape;
import net.montoyo.wd.utilities.ScreenIterator;
import net.montoyo.wd.utilities.VideoType;
import net.montoyo.wd.utilities.data.BlockSide;
import net.montoyo.wd.utilities.data.Rotation;
import net.montoyo.wd.utilities.data.ScreenLinkMode;
import net.montoyo.wd.utilities.data.ScreenShapeMode;
import net.montoyo.wd.utilities.math.MutableAABB;
import net.montoyo.wd.utilities.math.Vector2i;
import net.montoyo.wd.utilities.math.Vector3f;
import net.montoyo.wd.utilities.math.Vector3i;
import net.montoyo.wd.utilities.serialization.NameUUIDPair;
import net.montoyo.wd.utilities.serialization.TypeData;
import org.cef.browser.CefBrowser;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

import static net.montoyo.wd.block.PeripheralBlock.point;

public class ScreenBlockEntity extends BlockEntity {
    public ScreenBlockEntity(BlockPos arg2, BlockState arg3) {
        super(TileRegistry.SCREEN_BLOCK_ENTITY.get(), arg2, arg3);
    }

    public void forEachScreenBlocks(BlockSide side, Consumer<BlockPos> func) {
        ScreenData scr = getScreen(side);

        if (scr != null) {
            Vector3i origin = getShapeOrigin(scr);
            ScreenIterator it = new ScreenIterator(origin.toBlock(), side, scr.size);

            // TODO: cache chunk
            while (it.hasNext())
                func.accept(it.next());
        }
    }

    private final ArrayList<ScreenData> screens = new ArrayList<>();
    private net.minecraft.world.phys.AABB renderBB = new net.minecraft.world.phys.AABB(0.0, 0.0, 0.0, 1.0, 1.0, 1.0);
    private boolean loaded = true;
    public float ytVolume = Float.POSITIVE_INFINITY;

    public boolean isLoaded() {
        return loaded;
    }

    public void load() {
        loaded = true;
    }

    public void unload() {
        for (ScreenData scr : screens) {
            if (scr.browser != null) {
                scr.releaseBrowser(this);
            }
        }
        screens.clear();

        loaded = false;
    }

    private Vector3i getShapeOrigin(ScreenData scr) {
        Vector3i origin = new Vector3i(getBlockPos());
        if (level == null || !CommonConfig.Screen.keepShapeOnChange)
            return origin;

        Vector3i shapeOrigin = ScreenShape.findConnectedOrigin(level, getBlockPos(), scr.side, CommonConfig.Screen.maxScreenSizeX, CommonConfig.Screen.maxScreenSizeY);
        return shapeOrigin == null ? origin : shapeOrigin;
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);

        ListTag list = tag.getList("WDScreens", Tag.TAG_COMPOUND);
        if (list.isEmpty())
            return;

        // very important to close these
        for (ScreenData screen : screens) {
            if (screen.browser != null) {
                screen.releaseBrowser(this);
            }
        }

        screens.clear();
        for (int i = 0; i < list.size(); i++)
            screens.add(ScreenData.deserialize(list.getCompound(i)));
    }

    @Override
    public CompoundTag getUpdateTag() {
        CompoundTag tag = new CompoundTag();
        saveAdditional(tag);
        return tag;
    }

    @Override
    public void handleUpdateTag(CompoundTag tag) {
        load(tag);
        if (level != null && level.isClientSide && WebDisplays.PROXY instanceof ClientProxy proxy)
            proxy.ensureGroupsFresh();

        for (ScreenData screen : screens) {
            if (screen.browser == null) {
                if (screen.isLinked()) {
                    if (WebDisplays.PROXY instanceof ClientProxy proxy) {
                        LinkedScreenGroup group = proxy.getLinkedGroup(this, screen);
                        if (group != null)
                            group.ensureGroupBrowser(proxy);
                    }
                } else {
                    screen.createBrowser(this, false);
                }
            }
            if (screen.browser != null && !screen.isLinked())
                screen.browser.loadURL(screen.url);
        }
        updateAABB();
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);

        ListTag list = new ListTag();
        for (ScreenData scr : screens)
            list.add(scr.serialize());

        tag.put("WDScreens", list);
    }

    public ScreenData addScreen(BlockSide side, Vector2i size, @Nullable Vector2i resolution, @Nullable Player owner, boolean sendUpdate) {
        for (ScreenData scr : screens) {
            if (scr.side == side)
                return scr;
        }

        ScreenData ret = new ScreenData();
        ret.side = side;
        ret.size = size;
        ret.url = CommonConfig.Browser.homepage;
        ret.friends = new ArrayList<>();
        ret.friendRights = ScreenRights.DEFAULTS;
        ret.otherRights = ScreenRights.DEFAULTS;
        ret.upgrades = new ArrayList<>();
        ret.volume = (float) net.montoyo.wd.config.ClientConfig.AutoVolumeControl.defaultVolume;
        ret.autoVolume = net.montoyo.wd.config.ClientConfig.AutoVolumeControl.enableAutoVolume;
        ret.shapeMode = ScreenShapeMode.NONE;
        ret.linkId = "";
        ret.linkMode = ScreenLinkMode.JOINED;
        ret.linkOrigin = false;

        if (owner != null) {
            ret.owner = new NameUUIDPair(owner.getGameProfile());

            if (side == BlockSide.TOP || side == BlockSide.BOTTOM) {
                int rot = (int) Math.floor(((double) (owner.getYRot() * 4.0f / 360.0f)) + 2.5) & 3;

                if (side == BlockSide.TOP) {
                    if (rot == 1)
                        rot = 3;
                    else if (rot == 3)
                        rot = 1;
                }

                ret.rotation = Rotation.values()[rot];
            }
        }

        if (resolution == null || resolution.x < 1 || resolution.y < 1) {
            float psx = ((float) size.x) * 16.f - 4.f;
            float psy = ((float) size.y) * 16.f - 4.f;
            psx *= 8.f; //TODO: Use ratio in config file
            psy *= 8.f;

            ret.resolution = new Vector2i((int) psx, (int) psy);
        } else
            ret.resolution = resolution;

        ret.clampResolution();

        if (!level.isClientSide) {
            Vector3i origin = getShapeOrigin(ret);
            ret.setupRedstoneStatus(level, origin.toBlock());

            if (sendUpdate)
                WDNetworkRegistry.INSTANCE.send(PacketDistributor.NEAR.with(() -> point(level, getBlockPos())), new S2CMessageAddScreen(this, ret));
        }

        screens.add(ret);

        if (level.isClientSide)
            updateAABB();
        else
            setChanged();

//        level.blockEntityChanged(worldPosition);

        return ret;
    }

    public ScreenData getScreen(BlockSide side) {
        for (ScreenData scr : screens) {
            if (scr.side == side)
                return scr;
        }

        return null;
    }

    public int screenCount() {
        return screens.size();
    }

    public ScreenData getScreen(int idx) {
        return screens.get(idx);
    }

    public void clear() {
        // very important that these get closed
        for (ScreenData screen : screens)
            if (screen.browser != null) {
                screen.releaseBrowser(this);
            }
        screens.clear();

        if (!level.isClientSide)
            setChanged();
    }

    public static String url(String url) throws IOException {
        Log.info("URL received: " + url);
        /*
         * URL state is synchronized through the screen update packets below.
         * The former SyncPlugin pass rebuilt a player-to-player graph for every
         * URL change, despite not sending any packet, and retained player refs.
         */
        return url;
    }

    public void setScreenURL(BlockSide side, String url) throws IOException {
        ScreenData scr = getScreen(side);
        if (scr == null) {
            Log.error("Attempt to change URL of non-existing screen on side %s", side.toString());
            return;
        }
        if (scr.isLinked() && !scr.linkOrigin) {
            Log.warning("Blocked URL change on linked non-origin screen at %s (%s)", getBlockPos().toString(), side.toString());
            return;
        }

        String weburl = url(url);

        weburl = WebDisplays.applyBlacklist(weburl);
        scr.url = weburl;
        scr.videoType = VideoType.getTypeFromURL(weburl);

        if (level.isClientSide) {
            if (scr.browser != null && (!scr.isLinked() || scr.linkOrigin))
                scr.browser.loadURL(weburl);
        } else {
            WDNetworkRegistry.INSTANCE.send(PacketDistributor.NEAR.with(() -> point(level, getBlockPos())), S2CMessageScreenUpdate.setURL(this, side, weburl));
            if (scr.isLinked() && scr.linkOrigin)
                net.montoyo.wd.utilities.link.LinkedScreenHelper.propagateUrlFromOrigin(level, this, scr, weburl);
            setChanged();
        }
    }

    // TODO: is there a reason this is unused?
    public void removeScreen(BlockSide side) {
        int idx = -1;
        for (int i = 0; i < screens.size(); i++) {
            if (screens.get(i).side == side) {
                idx = i;
                break;
            }
        }

        if (idx < 0) {
            Log.error("Tried to delete non-existing screen on side %s", side.toString());
            return;
        }

        if (level.isClientSide) {
            if (screens.get(idx).browser != null) {
                screens.get(idx).releaseBrowser(this);
            }
        } else
            WDNetworkRegistry.INSTANCE.send(PacketDistributor.NEAR.with(() -> point(level, getBlockPos())), new S2CMessageScreenUpdate(this.getBlockPos(), side)); //Delete the screen

        screens.remove(idx);

        if (!level.isClientSide) {
            if (screens.isEmpty()) { //No more screens: remove tile entity
                BlockState current = level.getBlockState(getBlockPos());
                level.setBlockAndUpdate(getBlockPos(), current.setValue(ScreenBlock.hasTE, false));
            } else
                setChanged();
        }
    }

    public void setResolution(BlockSide side, Vector2i res) {
        if (res.x < 1 || res.y < 1) {
            Log.warning("Call to TileEntityScreen.setResolution(%s) with suspicious values X=%d and Y=%d", side.toString(), res.x, res.y);
            return;
        }

        ScreenData scr = getScreen(side);
        if (scr == null) {
            Log.error("Tried to change resolution of non-existing screen on side %s", side.toString());
            return;
        }
        if (net.montoyo.wd.utilities.link.LinkedScreenHelper.isLinkedSlave(scr)) {
            Log.warning("Blocked resolution change on linked slave screen at %s (%s)", getBlockPos().toString(), side.toString());
            return;
        }

        scr.resolution = res;
        scr.clampResolution();

        if (level.isClientSide) {
            WebDisplays.PROXY.screenUpdateResolutionInGui(new Vector3i(getBlockPos()), side, res);

            if (scr.browser != null) {
                scr.releaseBrowser(this); //Will be re-created by renderer
            }
        } else {
            WDNetworkRegistry.INSTANCE.send(PacketDistributor.NEAR.with(() -> point(level, getBlockPos())), S2CMessageScreenUpdate.setResolution(this, side, res));
            if (scr.isLinked() && scr.linkOrigin)
                net.montoyo.wd.utilities.link.LinkedScreenHelper.propagateResolutionFromOrigin(level, this, scr, scr.resolution);
            setChanged();
        }
    }

    public void setSize(BlockSide side, Vector2i size) {
        if (size == null || size.x < 1 || size.y < 1) {
            Log.warning("Call to TileEntityScreen.setSize(%s) with suspicious values X=%d and Y=%d", side.toString(), size == null ? -1 : size.x, size == null ? -1 : size.y);
            return;
        }

        ScreenData scr = getScreen(side);
        if (scr == null) {
            Log.error("Tried to change size of non-existing screen on side %s", side.toString());
            return;
        }

        if (scr.size.x == size.x && scr.size.y == size.y)
            return;

        scr.size = size;

        if (!level.isClientSide && scr.redstoneStatus != null) {
            scr.redstoneStatus = null;
            Vector3i origin = getShapeOrigin(scr);
            scr.setupRedstoneStatus(level, origin.toBlock());
        }

        if (level.isClientSide) {
            updateAABB();
        } else {
            WDNetworkRegistry.INSTANCE.send(PacketDistributor.NEAR.with(() -> point(level, getBlockPos())), S2CMessageScreenUpdate.size(this, side, size));
            setChanged();
        }
    }

    private static Player getLaserUser(ScreenData scr) {
        if (scr.laserUser != null) {
            if (scr.laserUser.isRemoved() || !scr.laserUser.getItemInHand(InteractionHand.MAIN_HAND).getItem().equals(ItemRegistry.LASER_POINTER.get()))
                scr.laserUser = null;
        }

        return scr.laserUser;
    }

    private static void checkLaserUserRights(ScreenData scr) {
        if (scr.laserUser != null && (scr.rightsFor(scr.laserUser) & ScreenRights.INTERACT) == 0)
            scr.laserUser = null;
    }

    public void clearLaserUser(BlockSide side) {
        ScreenData scr = getScreen(side);

        if (scr != null)
            scr.laserUser = null;
    }

    public void click(BlockSide side, Vector2i vec) {
        ScreenData scr = getScreen(side);
        if (scr == null) {
            Log.error("Attempt click non-existing screen of side %s", side.toString());
            return;
        }

        if (level.isClientSide)
            Log.warning("TileEntityScreen.click() from client side is useless...");
        else if (getLaserUser(scr) == null)
            WDNetworkRegistry.INSTANCE.send(PacketDistributor.NEAR.with(() -> point(level, getBlockPos())), S2CMessageScreenUpdate.click(this, side, ClickControl.ControlType.CLICK, vec));
    }

    public void handleMouseEvent(BlockSide side, ClickControl.ControlType event, @Nullable Vector2i vec, int button) {
        if (button > 1) return; // buttons above 1 crash the game

        ScreenData scr = getScreen(side);
        if (scr == null) {
            Log.error("Attempt inject mouse events on non-existing screen of side %s", side.toString());
            return;
        }

        if (scr.browser instanceof MCEFBrowser mcefBrowser) {
            Vector2i scaled = null;
            if (vec != null) {
                if (scr.isLinked() && WebDisplays.PROXY instanceof ClientProxy proxy) {
                    LinkedScreenGroup group = proxy.getLinkedGroup(this, scr);
                    LinkedScreenGroup.Entry entry = group != null ? group.getEntry(scr) : null;
                    if (group != null && entry != null) {
                        Vector2i groupRes = group.getResolution();
                        Vector2i groupSize = group.getSize();
                        int localResX = scr.resolution.x;
                        int localResY = scr.resolution.y;
                        int groupResX = groupRes.x;
                        int groupResY = groupRes.y;

                        if (scr.rotation.isVertical) {
                            int tmp = localResX;
                            localResX = localResY;
                            localResY = tmp;
                            tmp = groupResX;
                            groupResX = groupResY;
                            groupResY = tmp;
                        }

                        double nx = localResX > 0 ? vec.x / (double) localResX : 0.0;
                        double ny = localResY > 0 ? vec.y / (double) localResY : 0.0;
                        Vector2i groupPos = new Vector2i();
                        if (group.isDiagonalLayout()) {
                            net.montoyo.wd.utilities.link.DiagonalCornerHelper.mapDiagonalHitToGroup(entry.chainIndex, scr.size.x, scr.size.y,
                                    nx, ny, groupSize.x, groupSize.y, groupRes, groupPos);
                        } else if (group.isCylinderLayout()) {
                            net.montoyo.wd.utilities.link.CylinderScreenHelper.mapCylinderBarHit(
                                    entry, nx, ny, groupSize, groupRes, groupPos, group.isTileUv());
                        } else if (group.isRoundLayout() && group.isTileUv()) {
                            net.montoyo.wd.utilities.link.RoundScreenHelper.mapRoundTileHitToGroup(nx, ny, groupRes, groupPos);
                        } else if (group.isRoundLayout()) {
                            net.montoyo.wd.utilities.link.RoundScreenHelper.mapRoundHitToGroup(entry, nx, ny, scr.size.x, groupSize, groupRes, groupPos);
                        } else {
                            double gx = entry.offset.x + nx * scr.size.x;
                            double gy = entry.offset.y + ny * scr.size.y;
                            groupPos.x = groupSize.x > 0 ? (int) Math.round(gx / groupSize.x * groupResX) : vec.x;
                            groupPos.y = groupSize.y > 0 ? (int) Math.round(gy / groupSize.y * groupResY) : vec.y;
                        }
                        scaled = group.scaleInputToEffective(groupPos, scr.rotation, null);
                    } else {
                        scaled = scr.scaleInputToEffective(vec, null);
                    }
                } else {
                    scaled = scr.scaleInputToEffective(vec, null);
                }
            }
            if (button == 1) button = 0;
            else if (button == 0) button = 1;

            if (event == ClickControl.ControlType.CLICK) {
                if (scaled != null) {
                    mcefBrowser.sendMouseMove(scaled.x, scaled.y);                                            //Move to target
                    mcefBrowser.sendMousePress(scaled.x, scaled.y, button);                              //Press
                    mcefBrowser.sendMouseRelease(scaled.x, scaled.y, button);                            //Release
                }
            } else if (event == ClickControl.ControlType.DOWN) {
                if (scaled != null) {
                    mcefBrowser.sendMouseMove(scaled.x, scaled.y);                                            //Move to target
                    mcefBrowser.sendMousePress(scaled.x, scaled.y, button);                              //Press
                }
            } else if (event == ClickControl.ControlType.MOVE)
                if (scaled != null)
                    mcefBrowser.sendMouseMove(scaled.x, scaled.y);                                            //Move
            else if (event == ClickControl.ControlType.UP)
                mcefBrowser.sendMouseRelease(scr.lastMousePos.x, scr.lastMousePos.y, button);  //Release

            mcefBrowser.setFocus(true);

            if (scaled != null) {
                scr.lastMousePos.x = scaled.x;
                scr.lastMousePos.y = scaled.y;
            }
        }
    }

//	public void updateJSRedstone(BlockSide side, Vector2i vec, int redstoneLevel) {
//		Screen scr = getScreen(side);
//		if (scr == null) {
//			Log.error("Called updateJSRedstone on non-existing side %s", side.toString());
//			return;
//		}
//
//		if (level.isClientSide) {
//			if (scr.browser != null)
//				scr.browser.runJS("if(typeof webdisplaysRedstoneCallback == \"function\") webdisplaysRedstoneCallback(" + vec.x + ", " + vec.y + ", " + redstoneLevel + ");", "");
//		} else {
//			boolean sendMsg = false;
//
//			if (scr.redstoneStatus == null) {
//				scr.setupRedstoneStatus(level, getBlockPos());
//				sendMsg = true;
//			} else {
//				int idx = vec.y * scr.size.x + vec.x;
//
//				if (scr.redstoneStatus.get(idx) != redstoneLevel) {
//					scr.redstoneStatus.set(idx, redstoneLevel);
//					sendMsg = true;
//				}
//			}
//
////            if (sendMsg)
////                WDNetworkRegistry.INSTANCE.send(PacketDistributor.NEAR.with(() -> point(level, getBlockPos())), S2CMessageScreenUpdate.jsRedstone(this, side, vec, redstoneLevel));
//		}
//	}
//
//	public void handleJSRequest(ServerPlayer src, BlockSide side, int reqId, JSServerRequest req, Object[] data) {
//		if (level.isClientSide) {
//			Log.error("Called handleJSRequest client-side");
//			return;
//		}
//
//		Screen scr = getScreen(side);
//		if (scr == null) {
//			Log.error("Called handleJSRequest on non-existing side %s", side.toString());
//			WDNetworkRegistry.INSTANCE.send(PacketDistributor.PLAYER.with(() -> src), new S2CMessageJSResponse(reqId, req, 403, "Invalid side"));
//			return;
//		}
//
//		if (!scr.owner.uuid.equals(src.getGameProfile().getId())) {
//			Log.warning("Player %s (UUID %s) tries to use the redstone output API on a screen he doesn't own!", src.getName(), src.getGameProfile().getId().toString());
//			WDNetworkRegistry.INSTANCE.send(PacketDistributor.PLAYER.with(() -> src), new S2CMessageJSResponse(reqId, req, 403, "Only the owner can do that"));
//			return;
//		}
//
//		if (scr.upgrades.stream().noneMatch(DefaultUpgrade.REDOUTPUT::matchesRedInput)) {
//			WDNetworkRegistry.INSTANCE.send(PacketDistributor.PLAYER.with(() -> src), new S2CMessageJSResponse(reqId, req, 403, "Missing upgrade"));
//			return;
//		}
//
//		if (req == JSServerRequest.CLEAR_REDSTONE) {
//			final BlockPos.MutableBlockPos mbp = new BlockPos.MutableBlockPos();
//			final Vector3i vec1 = new Vector3i(getBlockPos());
//			final Vector3i vec2 = new Vector3i();
//
//			for (int y = 0; y < scr.size.y; y++) {
//				vec2.set(vec1);
//
//				for (int x = 0; x < scr.size.x; x++) {
//					vec2.toBlock(mbp);
//
//					BlockState bs = level.getBlockState(mbp);
//					if (bs.getValue(BlockScreen.emitting))
//						level.setBlock(mbp, bs.setValue(BlockScreen.emitting, false), Block.UPDATE_ALL_IMMEDIATE);
//
//					vec2.add(side.right.x, side.right.y, side.right.z);
//				}
//
//				vec1.add(side.up.x, side.up.y, side.up.z);
//			}
//
//			WDNetworkRegistry.INSTANCE.send(PacketDistributor.PLAYER.with(() -> src), new S2CMessageJSResponse(reqId, req, new byte[0]));
//		} else if (req == JSServerRequest.SET_REDSTONE_AT) {
//			int x = (Integer) data[0];
//			int y = (Integer) data[1];
//			boolean state = (Boolean) data[2];
//
//			if (x < 0 || x >= scr.size.x || y < 0 || y >= scr.size.y)
//				WDNetworkRegistry.INSTANCE.send(PacketDistributor.PLAYER.with(() -> src), new S2CMessageJSResponse(reqId, req, 403, "Out of range"));
//			else {
//				BlockPos bp = (new Vector3i(getBlockPos())).addMul(side.right, x).addMul(side.up, y).toBlock();
//				BlockState bs = level.getBlockState(bp);
//
//				if (!bs.getValue(BlockScreen.emitting).equals(state))
//					level.setBlockAndUpdate(bp, bs.setValue(BlockScreen.emitting, state));
//
//				WDNetworkRegistry.INSTANCE.send(PacketDistributor.PLAYER.with(() -> src), new S2CMessageJSResponse(reqId, req, new byte[0]));
//			}
//		} else
//			WDNetworkRegistry.INSTANCE.send(PacketDistributor.PLAYER.with(() -> src), new S2CMessageJSResponse(reqId, req, 400, "Invalid request"));
//	}

    @Override
    public void onLoad() {
        if (level.isClientSide) {
            WebDisplays.PROXY.trackScreen(this, true);
        }
    }

    @Override
    public void onChunkUnloaded() {
        if (level.isClientSide) {
            WebDisplays.PROXY.trackScreen(this, false);

            for (ScreenData scr : screens) {
                if (scr.browser != null) {
                    scr.releaseBrowser(this);
                }
            }
        }
    }

    private void updateAABB() {
        MutableAABB box = null;

        for (ScreenData scr : screens) {
            Vector3i origin = getShapeOrigin(scr);
            Vector3i f = scr.side.forward;

            int fx = Math.max(f.x, 0);
            int fy = Math.max(f.y, 0);
            int fz = Math.max(f.z, 0);
            int ox = 0;
            if (scr.side.equals(BlockSide.NORTH)) ox = 1;
            int oz = 0;
            if (
                    scr.side.equals(BlockSide.EAST) ||
                            scr.side.equals(BlockSide.TOP) ||
                            scr.side.equals(BlockSide.BOTTOM)
            ) oz = 1;

            if (box == null) {
                box = new MutableAABB(
                        origin.x + fx + ox,
                        origin.y + fy,
                        origin.z + fz + oz,

                        origin.x + ox + scr.side.right.x * scr.size.x + fx + scr.side.up.x * scr.size.y,
                        origin.y + scr.side.right.y * scr.size.x + fy + scr.side.up.y * scr.size.y,
                        origin.z + oz + scr.side.right.z * scr.size.x + fz + scr.side.up.z * scr.size.y
                );
            } else {
                box.expand(
                        origin.x + fx + ox,
                        origin.y + fy,
                        origin.z + fz + oz,

                        origin.x + ox + scr.side.right.x * scr.size.x + fx + scr.side.up.x * scr.size.y,
                        origin.y + scr.side.right.y * scr.size.x + fy + scr.side.up.y * scr.size.y,
                        origin.z + oz + scr.side.right.z * scr.size.x + fz + scr.side.up.z * scr.size.y
                );
            }
        }

        if (box == null) renderBB = new AABB(worldPosition);
        else renderBB = box.toMc();
    }

    @Override
    @Nonnull
    public net.minecraft.world.phys.AABB getRenderBoundingBox() {
        // Expand the bounding box to force Minecraft to render the screen at greater distances
        // Minecraft culls BlockEntities based on their bounding box size
        // We expand it by the configured load distance to ensure rendering at the desired range
        double expandBy = Math.sqrt(net.montoyo.wd.WebDisplays.INSTANCE.loadDistance2);
        return renderBB.inflate(expandBy);
    }

//	//FIXME: Not called if enableSoundDistance is false
//	public void updateTrackDistance(double d, float masterVolume) {
//		final WebDisplays wd = WebDisplays.INSTANCE;
//		boolean needsComputation = true;
//		int intPart = 0; //Need to initialize those because the compiler is stupid
//		int fracPart = 0;
//
//		for (Screen scr : screens) {
//			if (scr.autoVolume && scr.videoType != null && scr.browser != null && !scr.browser.isPageLoading()) {
//				if (needsComputation) {
//					float dist = (float) Math.sqrt(d);
//					float vol;
//
//					if (dist <= wd.avDist100)
//						vol = masterVolume * wd.ytVolume;
//					else if (dist >= wd.avDist0)
//						vol = 0.0f;
//					else
//						vol = (1.0f - (dist - wd.avDist100) / (wd.avDist0 - wd.avDist100)) * masterVolume * wd.ytVolume;
//
//					if (Math.abs(ytVolume - vol) < 0.5f)
//						return; //Delta is too small
//
//					ytVolume = vol;
//					intPart = (int) vol; //Manually convert to string, probably faster in that case...
//					fracPart = ((int) (vol * 100.0f)) - intPart * 100;
//					needsComputation = false;
//				}
//
//				scr.browser.runJS(scr.videoType.getVolumeJSQuery(intPart, fracPart), "");
//			}
//		}
//	}

    public void updateClientSideURL(CefBrowser target, String url) {
        for (ScreenData scr : screens) {
            if (scr.browser == target) {
                // TODO: what? lol
                String webUrl;
                try {
                    webUrl = ScreenBlockEntity.url(url);
                } catch (IOException e) {
                    throw new RuntimeException(e);
                }
                boolean blacklisted = WebDisplays.isSiteBlacklisted(url);
                scr.url = blacklisted ? WebDisplays.BLACKLIST_URL : url; //FIXME: This is an invalid fix for something that CANNOT be fixed
                scr.videoType = VideoType.getTypeFromURL(scr.url);
                ytVolume = Float.POSITIVE_INFINITY; //Force volume update

                if (blacklisted && scr.browser != null)
                    scr.browser.loadURL(WebDisplays.BLACKLIST_URL);

                break;
            }
        }
    }

    @Override
    public void invalidateCaps() {
        super.invalidateCaps();

        if (level.isClientSide)
            onChunkUnloaded();
    }

    public void addFriend(ServerPlayer ply, BlockSide side, NameUUIDPair pair) {
        if (!level.isClientSide) {
            ScreenData scr = getScreen(side);
            if (scr == null) {
                Log.error("Tried to add friend to invalid screen side %s", side.toString());
                return;
            }

            if (!scr.friends.contains(pair)) {
                scr.friends.add(pair);
                (new ScreenConfigData(new Vector3i(getBlockPos()), side, scr)).updateOnly().sendTo(point(level, getBlockPos()));
                setChanged();
            }
        }
    }

    public void removeFriend(ServerPlayer ply, BlockSide side, NameUUIDPair pair) {
        if (!level.isClientSide) {
            ScreenData scr = getScreen(side);
            if (scr == null) {
                Log.error("Tried to remove friend from invalid screen side %s", side.toString());
                return;
            }

            if (scr.friends.remove(pair)) {
                checkLaserUserRights(scr);
                (new ScreenConfigData(new Vector3i(getBlockPos()), side, scr)).updateOnly().sendTo(point(level, getBlockPos()));
                setChanged();
            }
        }
    }

    public void setRights(ServerPlayer ply, BlockSide side, int fr, int or) {
        if (!level.isClientSide) {
            ScreenData scr = getScreen(side);
            if (scr == null) {
                Log.error("Tried to change rights of invalid screen on side %s", side.toString());
                return;
            }

            scr.friendRights = fr;
            scr.otherRights = or;

            checkLaserUserRights(scr);
            (new ScreenConfigData(new Vector3i(getBlockPos()), side, scr)).updateOnly().sendTo(point(level, getBlockPos()));
            setChanged();
        }
    }

    public void type(BlockSide side, String text, BlockPos soundPos) {
        type(side, text, soundPos, null);
    }

    public void type(BlockSide side, String text, BlockPos soundPos, @Nullable ServerPlayer sender) {
        ScreenData scr = getScreen(side);
        if (scr == null) {
            Log.error("Tried to type on invalid screen on side %s", side.toString());
            return;
        }

        if (level.isClientSide) {
            if (scr.browser instanceof MCEFBrowser mcefBrowser) {
                try {
                    if (text.startsWith("t")) {
                        for (int i = 1; i < text.length(); i++) {
                            char chr = text.charAt(i);
                            if (chr == 1)
                                break;

                            mcefBrowser.sendKeyTyped(chr, 0);
                        }
                    } else {
                        TypeData[] data = WebDisplays.GSON.fromJson(text, TypeData[].class);

                        for (TypeData ev : data) {
                            if (ev.getKeyCode() == 257) {
                                ev = new TypeData(
                                        ev.getAction(),
                                        10, ev.getModifier(),
                                        ev.getScanCode()
                                );
                            }

                            switch (ev.getAction()) {
                                case PRESS -> {
                                    mcefBrowser.sendKeyPress(ev.getKeyCode(), ev.getScanCode(), ev.getModifier());
                                    if (ev.getKeyCode() == 10)
                                        mcefBrowser.sendKeyTyped('\r', ev.getModifier());
                                }
                                case RELEASE ->
                                        mcefBrowser.sendKeyRelease(ev.getKeyCode(), ev.getScanCode(), ev.getModifier());
                                case TYPE ->
                                        mcefBrowser.sendKeyTyped((char) ev.getKeyCode(), ev.getModifier()); // TODO: check

                                default -> throw new RuntimeException("Invalid type action '" + ev.getAction() + '\'');
                            }
                        }
                    }
                } catch (Throwable t) {
                    Log.warningEx("Suspicious keyboard type packet received...", t);
                }
            }
        } else {
            WDNetworkRegistry.INSTANCE.send(PacketDistributor.NEAR.with(
                    sender != null ?
                            () -> point(sender, level, getBlockPos()) :
                            () -> point(level, getBlockPos())
            ), S2CMessageScreenUpdate.type(this, side, text));

            if (soundPos != null)
                playSoundAt(WebDisplays.INSTANCE.soundTyping, soundPos, 0.25f, 1.f);
        }
    }

    private void playSoundAt(SoundEvent snd, BlockPos at, float vol, float pitch) {
        double x = at.getX();
        double y = at.getY();
        double z = at.getZ();

        level.playSound(null, x + 0.5, y + 0.5, z + 0.5, snd, SoundSource.BLOCKS, vol, pitch);
    }

//	public void updateUpgrades(BlockSide side, ItemStack[] upgrades) {
//		if (!level.isClientSide) {
//			Log.error("Tried to call TileEntityScreen.updateUpgrades() from server side...");
//			return;
//		}
//
//		Screen scr = getScreen(side);
//		if (scr == null) {
//			Log.error("Tried to update upgrades on invalid screen on side %s", side.toString());
//			return;
//		}
//
//		scr.upgrades.clear();
//		Collections.addAll(scr.upgrades, upgrades);
//
//		if (scr.browser != null)
//			scr.browser.runJS("if(typeof webdisplaysUpgradesChanged == \"function\") webdisplaysUpgradesChanged();", "");
//	}

    private static String safeName(ItemStack is) {
        return is.getItem().getName(is).getString();
    }

    //If equal is null, no duplicate check is preformed
    public boolean addUpgrade(BlockSide side, ItemStack is, @Nullable Player player, boolean abortIfExisting) {
        if (level.isClientSide) {
            IUpgrade itemAsUpgrade = (IUpgrade) is.getItem();
            ScreenData scr = getScreen(side);
//            if (abortIfExisting && scr.upgrades.stream().anyMatch(otherStack -> itemAsUpgrade.isSameUpgrade(is, otherStack)))
//                return false; //Upgrade already exists
            ItemStack isCopy = is.copy(); //FIXME: Duct tape fix, because the original stack will be shrinked
            scr.upgrades.add(isCopy);
            itemAsUpgrade.onInstall(this, side, player, isCopy);
            return false;
        }

        ScreenData scr = getScreen(side);
        if (scr == null) {
            Log.error("Tried to add an upgrade on invalid screen on side %s", side.toString());
            return false;
        }

        if (!(is.getItem() instanceof IUpgrade)) {
            Log.error("Tried to add a non-upgrade item %s to screen (%s does not implement IUpgrade)", safeName(is), is.getItem().getClass().getCanonicalName());
            return false;
        }

        if (scr.upgrades.size() >= 16) {
            Log.error("Can't insert upgrade %s in screen %s at %s: too many upgrades already!", safeName(is), side.toString(), getBlockPos().toString());
            return false;
        }

        IUpgrade itemAsUpgrade = (IUpgrade) is.getItem();
        if (abortIfExisting && scr.upgrades.stream().anyMatch(otherStack -> itemAsUpgrade.isSameUpgrade(is, otherStack)))
            return false; //Upgrade already exists

        ItemStack isCopy = is.copy(); //FIXME: Duct tape fix, because the original stack will be shrinked
        isCopy.setCount(1);

        scr.upgrades.add(isCopy);
        if (player != null && !player.level().isClientSide) {
            WDNetworkRegistry.INSTANCE.send(PacketDistributor.NEAR.with(() -> point(level, getBlockPos())), S2CMessageScreenUpdate.upgrade(this, side, true, is));
            itemAsUpgrade.onInstall(this, side, player, isCopy);
            playSoundAt(WebDisplays.INSTANCE.soundUpgradeAdd, getBlockPos(), 1.0f, 1.0f);
        }
        setChanged();
        return true;
    }

    public boolean hasUpgrade(BlockSide side, ItemStack is) {
        ScreenData scr = getScreen(side);
        if (scr == null)
            return false;

        if (!(is.getItem() instanceof IUpgrade))
            return false;

        IUpgrade itemAsUpgrade = (IUpgrade) is.getItem();
        return scr.upgrades.stream().anyMatch(otherStack -> itemAsUpgrade.isSameUpgrade(is, otherStack));
    }

    public boolean hasUpgrade(BlockSide side, DefaultUpgrade du) {
        ScreenData scr = getScreen(side);
        if (du == DefaultUpgrade.LASERMOUSE) {
            return scr != null && scr.upgrades.stream().anyMatch(du::matchesLaserMouse);
        } else if (du == DefaultUpgrade.REDINPUT) {
            return scr != null && scr.upgrades.stream().anyMatch(du::matchesRedInput);
        } else if (du == DefaultUpgrade.GPS) {
            return scr != null && scr.upgrades.stream().anyMatch(du::matchesGps);
        } else if (du == DefaultUpgrade.REDOUTPUT) {
            return scr != null && scr.upgrades.stream().anyMatch(du::matchesRedOutput);
        } else {
            return false;
        }
    }

    public void removeUpgrade(BlockSide side, ItemStack is, @Nullable Player player) {
        if (level.isClientSide)
            return;

        ScreenData scr = getScreen(side);
        if (scr == null) {
            Log.error("Tried to remove an upgrade on invalid screen on side %s", side.toString());
            return;
        }

        if (!(is.getItem() instanceof IUpgrade)) {
            Log.error("Tried to remove a non-upgrade item %s to screen (%s does not implement IUpgrade)", safeName(is), is.getItem().getClass().getCanonicalName());
            return;
        }

        int idxToRemove = -1;
        IUpgrade itemAsUpgrade = (IUpgrade) is.getItem();

        for (int i = 0; i < scr.upgrades.size(); i++) {
            if (itemAsUpgrade.isSameUpgrade(is, scr.upgrades.get(i))) {
                idxToRemove = i;
                break;
            }
        }

        if (idxToRemove >= 0) {
            dropUpgrade(scr.upgrades.get(idxToRemove), side, player);
            scr.upgrades.remove(idxToRemove);
            if (player != null && !player.level().isClientSide) {
                WDNetworkRegistry.INSTANCE.send(PacketDistributor.NEAR.with(() -> point(level, getBlockPos())), S2CMessageScreenUpdate.upgrade(this, side, false, is));
                playSoundAt(WebDisplays.INSTANCE.soundUpgradeDel, getBlockPos(), 1.0f, 1.0f);
            }
            setChanged();
        } else
            Log.warning("Tried to remove non-existing upgrade %s to screen %s at %s", safeName(is), side.toString(), getBlockPos().toString());
    }

    private void dropUpgrade(ItemStack is, BlockSide side, @Nullable Player ply) {
        if (!((IUpgrade) is.getItem()).onRemove(this, side, ply, is)) { //Drop upgrade item
            boolean spawnDrop = true;

            if (ply != null) {
                if (ply.isCreative() || ply.addItem(is))
                    spawnDrop = false; //If in creative or if the item was added to the player's inventory, don't spawn drop entity
            }

            if (spawnDrop) {
                Vector3f pos = new Vector3f((float) this.getBlockPos().getX(), (float) this.getBlockPos().getY(), (float) this.getBlockPos().getZ());
                pos.addMul(side.backward.toFloat(), 1.5f);

                if (level != null) {
                    level.addFreshEntity(new ItemEntity(level, pos.x, pos.y, pos.z, is));
                }
            }
        }
    }

    private ScreenData getScreenForLaserOp(BlockSide side, Player ply) {
        if (level.isClientSide)
            return null;

        ScreenData scr = getScreen(side);
        if (scr == null) {
            Log.error("Called laser operation on invalid screen on side %s", side.toString());
            return null;
        }

        if ((scr.rightsFor(ply) & ScreenRights.INTERACT) == 0)
            return null; //Don't output an error, it can 'legally' happen

        if (scr.upgrades.stream().noneMatch(DefaultUpgrade.LASERMOUSE::matchesLaserMouse)) {
            Log.error("Called laser operation on side %s, but it's missing the laser sensor upgrade", side.toString());
            return null;
        }

        return scr; //Okay, go for it...
    }

    public void laserDownMove(BlockSide side, Player ply, Vector2i pos, boolean down, int button) {
        ScreenData scr = getScreenForLaserOp(side, ply);

        if (scr != null) {
            if (button == -1)
                WDNetworkRegistry.INSTANCE.send(PacketDistributor.NEAR.with(() -> point(ply, level, getBlockPos())), S2CMessageScreenUpdate.click(this, side, ClickControl.ControlType.MOVE, pos));
            else if (down)
                WDNetworkRegistry.INSTANCE.send(PacketDistributor.NEAR.with(() -> point(ply, level, getBlockPos())), S2CMessageScreenUpdate.click(this, side, ClickControl.ControlType.DOWN, pos));
            else
                WDNetworkRegistry.INSTANCE.send(PacketDistributor.NEAR.with(() -> point(ply, level, getBlockPos())), S2CMessageScreenUpdate.click(this, side, ClickControl.ControlType.UP, pos));
        }
    }

    public void laserUp(BlockSide side, Player ply, int button) {
        ScreenData scr = getScreenForLaserOp(side, ply);

        if (scr != null) {
            if (getLaserUser(scr) == ply) {
                scr.laserUser = null;
                WDNetworkRegistry.INSTANCE.send(PacketDistributor.NEAR.with(() -> point(ply, level, getBlockPos())), S2CMessageScreenUpdate.click(this, side, ClickControl.ControlType.UP, null));
            }
        }
    }

    public void onDestroy(@Nullable Player ply) {
        if (level != null && !level.isClientSide) {
            for (ScreenData scr : screens) {
                if (scr.isLinked() && scr.linkOrigin)
                    net.montoyo.wd.utilities.link.LinkedScreenHelper.promoteNewOriginOnServer(
                            level, getBlockPos(), scr, this, scr.side);
            }
        }

        for (ScreenData scr : screens) {
            scr.upgrades.forEach(is -> dropUpgrade(is, scr.side, ply));
            scr.upgrades.clear();
        }

        WDNetworkRegistry.INSTANCE.send(PacketDistributor.NEAR.with(() -> point(level, getBlockPos())), S2CMessageScreenUpdate.turnOff(getBlockPos(), null));
    }

    public void disableScreen(BlockSide side) {
        ScreenData remove = null;
        for (ScreenData screen : screens) {
            if (screen.side == side) {
                remove = screen;
                break;
            }
        }

        if (remove == null) return;

        if (level != null && !level.isClientSide) {
            final ScreenData scrn = remove;
            remove.upgrades.forEach(is -> dropUpgrade(is, scrn.side, null));
        }

        remove.upgrades.clear();
        if (remove.browser != null)
            remove.releaseBrowser(this);
        screens.remove(remove);
    }

    public void setOwner(BlockSide side, Player newOwner) {
        if (level.isClientSide) {
            Log.error("Called TileEntityScreen.setOwner() on client...");
            return;
        }

        if (newOwner == null) {
            Log.error("Called TileEntityScreen.setOwner() with null owner");
            return;
        }

        ScreenData scr = getScreen(side);
        if (scr == null) {
            Log.error("Called TileEntityScreen.setOwner() on invalid screen on side %s", side.toString());
            return;
        }

        scr.owner = new NameUUIDPair(newOwner.getGameProfile());
        WDNetworkRegistry.INSTANCE.send(PacketDistributor.NEAR.with(() -> point(level, getBlockPos())), S2CMessageScreenUpdate.owner(this, side, scr.owner));
        checkLaserUserRights(scr);
        setChanged();
    }

    public void setRotation(BlockSide side, Rotation rot) {
        ScreenData scr = getScreen(side);
        if (scr == null) {
            Log.error("Trying to change rotation of invalid screen on side %s", side.toString());
            return;
        }

        if (level.isClientSide) {
            boolean oldWasVertical = scr.rotation.isVertical;
            scr.rotation = rot;

            WebDisplays.PROXY.screenUpdateRotationInGui(new Vector3i(getBlockPos()), side, rot);

            if (scr.browser != null && oldWasVertical != rot.isVertical) {
                scr.releaseBrowser(this); //Will be re-created by renderer
            }
        } else {
            scr.rotation = rot;
            WDNetworkRegistry.INSTANCE.send(PacketDistributor.NEAR.with(() -> point(level, getBlockPos())), S2CMessageScreenUpdate.rotation(this, side, rot));
            setChanged();
        }
    }

    public void setShapeMode(BlockSide side, ScreenShapeMode mode) {
        ScreenData scr = getScreen(side);
        if (scr == null) {
            Log.error("Trying to change shape mode of invalid screen on side %s", side.toString());
            return;
        }

        if (net.montoyo.wd.utilities.link.LinkedScreenHelper.isLinkedSlave(scr)) {
            Log.warning("Blocked shape mode change on linked slave at %s (%s)", getBlockPos(), side);
            return;
        }

        if (getBlockState().getBlock() instanceof net.montoyo.wd.block.ScreenBlock sb && sb.isFlatPanel()
                && mode == ScreenShapeMode.CURVED_CORNER) {
            mode = ScreenShapeMode.NONE;
        }

        if (level.isClientSide) {
            scr.shapeMode = mode;
            WebDisplays.PROXY.screenUpdateShapeModeInGui(new Vector3i(getBlockPos()), side, mode);
            if (scr.isLinked() && scr.linkOrigin)
                net.montoyo.wd.utilities.link.LinkedScreenHelper.propagateShapeModeFromOrigin(level, this, scr, mode);
            if (net.montoyo.wd.WebDisplays.PROXY instanceof net.montoyo.wd.client.ClientProxy proxy)
                proxy.notifyLinkChanged();
        } else {
            scr.shapeMode = mode;
            WDNetworkRegistry.INSTANCE.send(PacketDistributor.NEAR.with(() -> point(level, getBlockPos())), S2CMessageScreenUpdate.shapeMode(this, side, mode));
            if (scr.isLinked() && scr.linkOrigin)
                net.montoyo.wd.utilities.link.LinkedScreenHelper.propagateShapeModeFromOrigin(level, this, scr, mode);
            setChanged();
        }
    }

    public void setLink(BlockSide side, String linkId, ScreenLinkMode mode, boolean origin) {
        ScreenData scr = getScreen(side);
        if (scr == null) {
            Log.error("Trying to change link of invalid screen on side %s", side.toString());
            return;
        }

        String newId = linkId == null ? "" : linkId.trim();
        ScreenLinkMode newMode = mode == null ? ScreenLinkMode.JOINED : mode;
        boolean linkChanged = !newId.equals(scr.linkId);
        boolean modeChanged = scr.linkMode != newMode;

        scr.linkId = newId;
        scr.linkMode = newMode;
        scr.linkOrigin = origin && !newId.isEmpty();

        if (level.isClientSide) {
            if (!newId.isEmpty() && scr.linkOrigin)
                net.montoyo.wd.utilities.link.LinkedScreenHelper.propagateLinkModeFromOrigin(level, this, scr);
            // Mode ROUND↔autre : il faut recréer / partager le browser du groupe.
            if ((linkChanged || modeChanged) && scr.browser != null)
                scr.releaseBrowser(this);
            if (net.montoyo.wd.WebDisplays.PROXY instanceof net.montoyo.wd.client.ClientProxy proxy)
                proxy.notifyLinkChanged();
        } else {
            WDNetworkRegistry.INSTANCE.send(PacketDistributor.NEAR.with(() -> point(level, getBlockPos())),
                S2CMessageScreenUpdate.link(this, side, newId, newMode, scr.linkOrigin));
            if (!newId.isEmpty()) {
                if (scr.linkOrigin) {
                    net.montoyo.wd.utilities.link.LinkedScreenHelper.propagateLinkModeFromOrigin(level, this, scr);
                    // 4 barres aux coins → étend les faces et les lie vraiment ensemble
                    if (newMode.isRound())
                        net.montoyo.wd.utilities.link.RoundRoomHelper.syncFromOrigin(level, this, scr);
                    net.montoyo.wd.utilities.link.LinkedScreenHelper.propagateUrlFromOrigin(level, this, scr, scr.url);
                } else
                    net.montoyo.wd.utilities.link.LinkedScreenHelper.syncSlaveFromOrigin(level, this, scr);
            }
            setChanged();
        }
    }

//	public void evalJS(BlockSide side, String code) {
//		Screen scr = getScreen(side);
//		if (scr == null) {
//			Log.error("Trying to run JS code on invalid screen on side %s", side.toString());
//			return;
//		}
//
//		if (level.isClientSide) {
//			if (scr.browser != null)
//				scr.browser.runJS(code, "");
//		}
////        else WDNetworkRegistry.INSTANCE.send(PacketDistributor.NEAR.with(() -> point(level, getBlockPos())), S2CMessageScreenUpdate.js(this, side, code));
//	}

    public void setAutoVolume(BlockSide side, boolean av) {
        ScreenData scr = getScreen(side);
        if (scr == null) {
            Log.error("Trying to toggle auto-volume on invalid screen (side %s)", side.toString());
            return;
        }

        scr.autoVolume = av;

        if (level.isClientSide)
            WebDisplays.PROXY.screenUpdateAutoVolumeInGui(new Vector3i(getBlockPos()), side, av);
        else {
            WDNetworkRegistry.INSTANCE.send(PacketDistributor.NEAR.with(() -> point(level, getBlockPos())), S2CMessageScreenUpdate.autoVolume(this, side, av));
            setChanged();
        }
    }

    public void refreshBrowser(BlockSide side) {
        ScreenData scr = getScreen(side);
        if (scr == null) {
            Log.error("Trying to refresh browser on invalid screen (side %s)", side.toString());
            return;
        }

        if (level.isClientSide) {
            scr.refreshBrowser(this);
        } else {
            WDNetworkRegistry.INSTANCE.send(PacketDistributor.NEAR.with(() -> point(level, getBlockPos())),
                S2CMessageScreenUpdate.refresh(this, side));
        }
    }

    public void applyTestPatternState(BlockSide side, boolean enabled) {
        ScreenData scr = getScreen(side);
        if (scr == null)
            return;
        scr.testPattern = enabled;
    }

    public void setTestPattern(BlockSide side, boolean enabled) {
        ScreenData scr = getScreen(side);
        if (scr == null) {
            Log.error("Trying to toggle test pattern on invalid screen (side %s)", side.toString());
            return;
        }

        if (net.montoyo.wd.utilities.link.LinkedScreenHelper.isLinkedSlave(scr)) {
            Log.warning("Blocked test pattern toggle on linked slave at %s (%s)", getBlockPos(), side);
            return;
        }

        applyTestPatternState(side, enabled);

        if (level.isClientSide) {
            if (scr.isLinked() && scr.linkOrigin)
                net.montoyo.wd.utilities.link.LinkedScreenHelper.propagateTestPatternClient(this, scr, enabled);
        } else {
            WDNetworkRegistry.INSTANCE.send(PacketDistributor.NEAR.with(() -> point(level, getBlockPos())),
                    S2CMessageScreenUpdate.testPattern(this, side, enabled));
            if (scr.isLinked() && scr.linkOrigin)
                net.montoyo.wd.utilities.link.LinkedScreenHelper.propagateTestPatternFromOrigin(level, this, scr, enabled);
            setChanged();
        }
    }

    public void deactivate() {
        for (ScreenData screen : screens) {
            if (screen.browser != null) {
                screen.releaseBrowser(this);
            }
        }
    }

    public void activate() {
        if (!(WebDisplays.PROXY instanceof ClientProxy proxy))
            return;

        proxy.ensureGroupsFresh();

        for (ScreenData screen : screens) {
            if (screen.browser != null)
                continue;

            if (screen.isLinked()) {
                LinkedScreenGroup group = proxy.getLinkedGroup(this, screen);
                if (group != null)
                    group.ensureGroupBrowser(proxy);
            } else {
                screen.createBrowser(this, false);
            }
        }
    }

    public void interact(BlockHitResult result, Consumer<Vector2i> func) {
        BlockState state = getBlockState();
        if (state.getBlock() instanceof ScreenBlock) {
            Vector3i pos = new Vector3i(result.getBlockPos());
            BlockSide side = BlockSide.values()[result.getDirection().ordinal()];

            if (CommonConfig.Screen.keepShapeOnChange) {
                pos = ScreenShape.findConnectedOrigin(Minecraft.getInstance().level, result.getBlockPos(), side, CommonConfig.Screen.maxScreenSizeX, CommonConfig.Screen.maxScreenSizeY);
            } else {
                Multiblock.findOrigin(Minecraft.getInstance().level, pos, side, null);
            }

            //Since rights aren't synchronized, let the server check them for us...
            ScreenData scr = this.getScreen(side);

            if (scr.browser != null) {
                float hitX = ((float) result.getLocation().x) - (float) pos.x;
                float hitY = ((float) result.getLocation().y) - (float) pos.y;
                float hitZ = ((float) result.getLocation().z) - (float) pos.z;
                Vector2i tmp = new Vector2i();

                if (ScreenBlock.hit2pixels(side, Minecraft.getInstance().level, pos.toBlock(), getBlockPos(), scr, hitX, hitY, hitZ, tmp)) {
                    func.accept(tmp);
                }
            }
        }
    }

    public BlockHitResult trace(BlockSide side, Vec3 start, Vec3 look) {
        AABB box = getRenderBoundingBox();
        double pHitDistance = box.distanceToSqr(start) + 2;

        Vec3 vec32 = start.add(look.x * pHitDistance, look.y * pHitDistance, look.z * pHitDistance);

        box = box.move(
                -getBlockPos().getX(),
                -getBlockPos().getY(),
                -getBlockPos().getZ()
        );

        BlockHitResult bhr = AABB.clip(Arrays.asList(box), start, vec32, getBlockPos());
        if (bhr == null || bhr.getType() != HitResult.Type.BLOCK || bhr.getDirection().ordinal() != side.ordinal()) {
            bhr = AABB.clip(Arrays.asList(box), vec32, start, getBlockPos());
            if (bhr == null || bhr.getType() != HitResult.Type.BLOCK || bhr.getDirection().ordinal() != side.ordinal()) {
                return BlockHitResult.miss(
                        vec32,
                        bhr == null ? Direction.getNearest(look.x, look.y, look.z).getOpposite() : bhr.getDirection(),
                        getBlockPos()
                );
            }
        }

        return bhr;
    }

//    @Override
//    public boolean shouldRefresh(Level world, BlockPos pos, @Nonnull BlockState oldState, @Nonnull BlockState newState) {
//        if(oldState.getBlock() != WebDisplays.INSTANCE.blockScreen || newState.getBlock() != WebDisplays.INSTANCE.blockScreen)
//            return true;
//
//        return oldState.getValue(BlockScreen.hasTE) != newState.getValue(BlockScreen.hasTE);
//    }
}
