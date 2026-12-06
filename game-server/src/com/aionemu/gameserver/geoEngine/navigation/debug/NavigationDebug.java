package com.aionemu.gameserver.geoEngine.navigation.debug;

import java.util.ArrayList;
import java.util.List;

import com.aionemu.gameserver.configs.administration.CommandsConfig;
import com.aionemu.gameserver.geoEngine.math.Vector3f;
import com.aionemu.gameserver.geoEngine.navigation.BlockedNodes;
import com.aionemu.gameserver.geoEngine.navigation.model.Graph;
import com.aionemu.gameserver.geoEngine.navigation.movement.GeoGroundProbe;
import com.aionemu.gameserver.geoEngine.navigation.movement.MovementCheck;
import com.aionemu.gameserver.geoEngine.navigation.search.PathSearch;
import com.aionemu.gameserver.geoEngine.navigation.search.SearchResult;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.AionServerPacket;
import com.aionemu.gameserver.network.aion.serverpackets.SM_RENDER_PATH;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.world.WorldMapInstance;
import com.aionemu.gameserver.world.geo.GeoService;

public final class NavigationDebug {

	private static final String NAVDEBUG_ALIAS = "navdebug";
	private static final int MAX_VERTICES = (AionServerPacket.MAX_BODY_SIZE - 3) / (3 * Float.BYTES);

	private NavigationDebug() {
	}

	/**
	 * Runs the ground search with the map's graph and the instance's current placeables.
	 */
	public static SearchResult findRoute(Graph graph, int worldId, int instanceId, float[] start, float[] goal) {
		GeoService geo = GeoService.getInstance();
		BlockedNodes nodes = geo.getBlockedNodes(worldId);
		WorldProbe probe = new WorldProbe(new GeoGroundProbe(geo, worldId, instanceId, null), nodes == null ? null : nodes.forInstance(instanceId));
		return PathSearch.findRoute(graph, worldId, start, goal, 0, probe, new MovementCheck(probe, worldId));
	}

	/**
	 * Draws the route for the requesting player and returns the number of vertices sent.
	 */
	public static int render(Player player, float[][] points) {
		List<Vector3f> vertices = vertices(points);
		PacketSendUtility.sendPacket(player, new SM_RENDER_PATH(vertices));
		return vertices.size();
	}

	public static void clear(Player player) {
		PacketSendUtility.sendPacket(player, new SM_RENDER_PATH(List.of()));
	}

	/**
	 * Publishes a route to the players who have the access level of the navdebug command and currently have this NPC targeted.
	 */
	public static void renderNpcPath(Npc npc, float[][] points) {
		Byte level = CommandsConfig.ACCESS_LEVELS.get(NAVDEBUG_ALIAS);
		if (level == null)
			return;
		WorldMapInstance instance = npc.getWorldMapInstance();
		List<Player> viewers = npc.getKnownList().streamPlayers()
				.filter(player -> player.hasAccess(level) && player.getTarget() == npc && player.isSpawned() && player.getWorldMapInstance() == instance)
				.toList();
		if (!viewers.isEmpty()) {
			List<Vector3f> vertices = points == null ? List.of() : vertices(points);
			viewers.forEach(player -> PacketSendUtility.sendPacket(player, new SM_RENDER_PATH(vertices)));
		}
	}

	private static List<Vector3f> vertices(float[][] points) {
		// The client replaces its vertex list on each packet. Keep a continuous prefix if the route exceeds one packet.
		int count = Math.min(points.length, MAX_VERTICES);
		List<Vector3f> vertices = new ArrayList<>(count);
		for (int i = 0; i < count; i++) {
			float[] point = points[i];
			vertices.add(new Vector3f(point[0], point[1], point[2] + 1));
		}
		return vertices;
	}
}
