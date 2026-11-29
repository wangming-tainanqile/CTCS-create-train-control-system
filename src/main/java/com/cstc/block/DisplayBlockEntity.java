package com.cstc.block;

import com.cstc.network.ClientboundDisplayPacket;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.station.GlobalStation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.UUID;

/**
 * Holds the live data rendered on a train/station display block. The same block
 * entity works both when placed in the world and when assembled onto a train:
 * Create captures the BE into the contraption and renders it with the standard
 * BlockEntityRenderer registered for this type.
 */
public class DisplayBlockEntity extends BlockEntity {

    public static final int SPEED = 0;
    public static final int STATION = 1;

    private int screenType = SPEED;
    private UUID trainId = null;

    // Live snapshot consumed by the renderer (client side).
    public String title = "";
    public String trainName = "";
    public float speedKmh = 0F;
    public double throttle = 0D;
    public float configuredMax = 0F;
    public float limitKmh = Float.MAX_VALUE;
    public int atpZone = 0;
    public float atpDistance = 0F;
    public boolean atpInstalled = false;
    public String stationName = "";
    public float stationDistance = -1F;
    public boolean stationAlert = false;
    /** Blocks of track left before the next junction / end of line. */
    public float junctionDistance = -1F;
    /** Right-of-way state mirrored from the server for the HUD-style screen. */
    public int priority = com.cstc.train.TrainProfile.DEFAULT_PRIORITY;
    public boolean yielding = false;
    public boolean passingAside = false;
    public boolean hasData = false;

    public DisplayBlockEntity(BlockPos pos, BlockState state) {
        super(com.cstc.CSTCMod.DISPLAY_BE.get(), pos, state);
        if (state.getBlock() instanceof StationDisplayBlock)
            this.screenType = STATION;
    }

    public int getScreenType() {
        return screenType;
    }

    public void setScreenType(int screenType) {
        this.screenType = screenType;
    }

    public UUID getTrainId() {
        return trainId;
    }

    public void setTrainId(UUID trainId) {
        this.trainId = trainId;
    }

    /** Copies a snapshot into the render fields. Returns true when something visibly changed. */
    public boolean apply(ClientboundDisplayPacket p) {
        boolean changed = !hasData
                || Math.abs(speedKmh - p.speedKmh()) > 0.05F
                || limitKmh != p.limitKmh()
                || configuredMax != p.configuredMaxKmh()
                || atpZone != p.atpZone()
                || atpInstalled != p.atpInstalled()
                || stationAlert != p.stationAlert()
                || !stationName.equals(p.stationName())
                || Math.abs(stationDistance - p.stationDistance()) > 0.5F
                || yielding != p.yielding()
                || passingAside != p.passingAside()
                || priority != p.priority()
                || !trainName.equals(p.trainName());
        hasData = true;
        trainName = p.trainName() == null ? "" : p.trainName();
        speedKmh = p.speedKmh();
        throttle = p.throttle();
        configuredMax = p.configuredMaxKmh();
        limitKmh = p.limitKmh();
        atpZone = p.atpZone();
        atpDistance = p.atpDistance();
        atpInstalled = p.atpInstalled();
        stationName = p.stationName() == null ? "" : p.stationName();
        stationDistance = p.stationDistance();
        stationAlert = p.stationAlert();
        priority = p.priority();
        yielding = p.yielding();
        passingAside = p.passingAside();
        return changed;
    }

    public void clearData() {
        hasData = false;
    }

    /** Pushes the snapshot to nearby clients so the renderer shows fresh values. */
    public void sync() {
        if (level == null || level.isClientSide)
            return;
        setChanged();
        BlockState state = getBlockState();
        level.sendBlockUpdated(getBlockPos(), state, state, Block.UPDATE_ALL);
    }

    /** Server tick: refresh a world-placed screen from the closest train, every 10 ticks. */
    public static void serverTick(Level level, BlockPos pos, BlockState state, DisplayBlockEntity be) {
        if (level.isClientSide || level.getGameTime() % 10 != 0)
            return;

        try {
            Train train = resolveTrain(level, pos, be);
            if (train == null) {
                if (be.hasData || be.trainId != null) {
                    be.clearData();
                    be.trainId = null;
                    be.sync();
                }
                return;
            }
            if (be.trainId == null) {
                be.trainId = train.id;
                be.sync();
            }
            if (com.cstc.network.DisplayPackets.fill(be, train, level))
                be.sync();
        } catch (LinkageError | RuntimeException t) {
            // A broken screen must not take the server tick loop down with it.
            com.cstc.CSTCMod.reportFailure("display tick", t);
        }
    }

    private static Train resolveTrain(Level level, BlockPos pos, DisplayBlockEntity be) {
        if (Create.RAILWAYS == null || Create.RAILWAYS.trains == null)
            return null;
        if (be.trainId != null) {
            Train bound = Create.RAILWAYS.trains.get(be.trainId);
            if (bound != null && !bound.derailed)
                return bound;
        }
        UUID nearest = findTrainForDisplay(level, pos);
        return nearest == null ? null : Create.RAILWAYS.trains.get(nearest);
    }

    /**
     * Station-bound train first, then the nearest physical train. Kept inline on
     * this class so no helper class has to be resolved at runtime by the screen.
     */
    @javax.annotation.Nullable
    public static UUID findTrainForDisplay(Level level, BlockPos pos) {
        return findTrainForDisplay(level, pos, null);
    }

    /**
     * Picks the train a block should bind to.
     *
     * <p>Order matters, because "which train is this" is genuinely ambiguous once
     * more than one is around:
     * <ol>
     *   <li>the train the player is riding or standing on - always what they mean;</li>
     *   <li>a train parked at a station within 32 blocks;</li>
     *   <li>the closest carriage within 64 blocks, moving or not.</li>
     * </ol>
     * Step 3 is what makes a computer next to a running or stabled train work at
     * all; the old code only ever looked at {@link Train#getCurrentStation()},
     * which is null unless the train is actually dwelling at a stop.
     */
    @javax.annotation.Nullable
    public static UUID findTrainForDisplay(Level level, BlockPos pos,
                                           @javax.annotation.Nullable net.minecraft.world.entity.player.Player player) {
        if (Create.RAILWAYS == null || Create.RAILWAYS.trains == null)
            return null;

        if (player != null && player.getVehicle() instanceof CarriageContraptionEntity riding) {
            Carriage carriage = riding.getCarriage();
            if (carriage != null && carriage.train != null
                    && carriage.train.id != null && !carriage.train.derailed)
                return carriage.train.id;
        }

        UUID atStation = null;
        double stationBest = 32.0 * 32.0;
        for (Train train : Create.RAILWAYS.trains.values()) {
            if (train == null || train.derailed || train.id == null)
                continue;
            GlobalStation station = train.getCurrentStation();
            if (station == null || station.getBlockEntityPos() == null)
                continue;
            double distance = pos.distSqr(station.getBlockEntityPos());
            if (distance < stationBest) {
                stationBest = distance;
                atStation = train.id;
            }
        }
        if (atStation != null)
            return atStation;

        UUID nearest = null;
        double nearestBest = 64.0 * 64.0;
        for (Train train : Create.RAILWAYS.trains.values()) {
            if (train == null || train.derailed || train.id == null || train.carriages == null)
                continue;
            for (Carriage carriage : train.carriages) {
                if (carriage == null)
                    continue;
                double distance = Double.MAX_VALUE;
                CarriageContraptionEntity entity = carriage.anyAvailableEntity();
                if (entity != null && entity.level() == level) {
                    distance = entity.blockPosition().distSqr(pos);
                } else if (train.graph != null && carriage.getLeadingPoint() != null) {
                    // Servers may not have the contraption entity loaded; fall back to
                    // the carriage's position on the track graph.
                    distance = net.minecraft.world.phys.Vec3.atCenterOf(pos)
                            .distanceToSqr(carriage.getLeadingPoint().getPosition(train.graph));
                }
                if (distance < nearestBest) {
                    nearestBest = distance;
                    nearest = train.id;
                }
            }
        }
        if (nearest != null)
            return nearest;

        // Last resort: exactly one train exists in this world and it is not absurdly
        // far away. Without this, a single-train test world reports "no train" even
        // when the train is plainly visible a couple of chunks off.
        Train only = null;
        for (Train train : Create.RAILWAYS.trains.values()) {
            if (train == null || train.derailed || train.id == null)
                continue;
            if (only != null)
                return null;
            only = train;
        }
        if (only == null)
            return null;
        if (only.carriages != null && !only.carriages.isEmpty()) {
            Carriage first = only.carriages.get(0);
            CarriageContraptionEntity entity = first == null ? null : first.anyAvailableEntity();
            if (entity != null && entity.level() == level
                    && entity.blockPosition().distSqr(pos) > 256.0 * 256.0)
                return null;
        }
        return only.id;
    }

    // ---------------------------------------------------------------- persistence

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("ScreenType", screenType);
        if (trainId != null)
            tag.putUUID("TrainId", trainId);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        screenType = tag.getInt("ScreenType");
        trainId = tag.hasUUID("TrainId") ? tag.getUUID("TrainId") : null;
        readSnapshot(tag);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        saveAdditional(tag, registries);
        writeSnapshot(tag);
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    private void writeSnapshot(CompoundTag tag) {
        tag.putBoolean("HasData", hasData);
        tag.putString("TrainName", trainName);
        tag.putFloat("SpeedKmh", speedKmh);
        tag.putDouble("Throttle", throttle);
        tag.putFloat("ConfiguredMax", configuredMax);
        tag.putFloat("LimitKmh", limitKmh);
        tag.putInt("AtpZone", atpZone);
        tag.putFloat("AtpDistance", atpDistance);
        tag.putBoolean("AtpInstalled", atpInstalled);
        tag.putString("StationName", stationName);
        tag.putFloat("StationDistance", stationDistance);
        tag.putBoolean("StationAlert", stationAlert);
        tag.putFloat("JunctionDistance", junctionDistance);
        tag.putInt("Priority", priority);
        tag.putBoolean("Yielding", yielding);
        tag.putBoolean("PassingAside", passingAside);
    }

    private void readSnapshot(CompoundTag tag) {
        hasData = tag.getBoolean("HasData");
        trainName = tag.getString("TrainName");
        speedKmh = tag.getFloat("SpeedKmh");
        throttle = tag.getDouble("Throttle");
        configuredMax = tag.getFloat("ConfiguredMax");
        limitKmh = tag.contains("LimitKmh") ? tag.getFloat("LimitKmh") : Float.MAX_VALUE;
        atpZone = tag.getInt("AtpZone");
        atpDistance = tag.getFloat("AtpDistance");
        atpInstalled = tag.getBoolean("AtpInstalled");
        stationName = tag.getString("StationName");
        stationDistance = tag.contains("StationDistance") ? tag.getFloat("StationDistance") : -1F;
        stationAlert = tag.getBoolean("StationAlert");
        junctionDistance = tag.contains("JunctionDistance") ? tag.getFloat("JunctionDistance") : -1F;
        priority = tag.contains("Priority") ? tag.getInt("Priority")
                : com.cstc.train.TrainProfile.DEFAULT_PRIORITY;
        yielding = tag.getBoolean("Yielding");
        passingAside = tag.getBoolean("PassingAside");
    }
}
