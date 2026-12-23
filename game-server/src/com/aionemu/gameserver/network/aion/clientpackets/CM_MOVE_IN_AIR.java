package com.aionemu.gameserver.network.aion.clientpackets;

import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.geometry.Point3D;
import com.aionemu.gameserver.model.templates.flypath.FlightPath;
import com.aionemu.gameserver.model.templates.flypath.FlyPathEntry;
import com.aionemu.gameserver.network.aion.AionClientPacket;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.world.World;

/**
 * Packet about player flying teleport movement.
 * 
 * @author -Nemesiss-, Sweetkr, KID
 */
public class CM_MOVE_IN_AIR extends AionClientPacket {

	// Retail allows 170 m. Use a smaller radius to limit detours while allowing for interpolation error on bends.
	private static final float MAX_WINDSTREAM_DEVIATION = 40;

	private int worldId;
	private float x, y, z;
	private byte heading;
	private int progress;

	@Override
	protected void readImpl() {
		worldId = readD();
		x = readF();
		y = readF();
		z = readF();
		heading = readC();
		progress = readD();
	}

	@Override
	protected void runImpl() {
		Player player = getConnection().getActivePlayer();
		if (!player.isSpawned())
			return;
		if (!player.isUsingFlightTransporterOrWindstream() || worldId != player.getPosition().getClientWorldId())
			return;

		FlightPath flightPath = player.getFlightPath();
		if (!isOnWindstreamPath(flightPath))
			return;
		flightPath.setDistance(progress);

		if (player.isProtectionActive())
			player.getController().stopProtectionActiveTask();

		World.getInstance().updatePositionBeforeControllerNotice(player, x, y, z, heading);
		if (player.isDead() || !player.isSpawned())
			return;
		player.getMoveController().onMoveFromClient();
		player.getMoveController().clearPrediction(); // on a flight path the move requests of CM_MOVE do not give the direction
		player.getController().onMove();
	}

	private boolean isOnWindstreamPath(FlightPath flightPath) {
		if (flightPath.getType() != FlightPath.Type.WINDSTREAM)
			return true;
		FlyPathEntry path = DataManager.FLY_PATH.getPathTemplate(flightPath.getId() / 1000);
		if (path == null || !path.isWindstream() || !flightPath.isProgressReachable(progress))
			return false;
		Point3D position = path.getWindstreamPosition(progress + flightPath.getBoostGain(progress));
		return PositionUtil.isInRange(x, y, z, position.getX(), position.getY(), position.getZ(), MAX_WINDSTREAM_DEVIATION);
	}
}
