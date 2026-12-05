package admincommands;

import com.aionemu.gameserver.geoEngine.navigation.debug.NavigationDebug;
import com.aionemu.gameserver.geoEngine.navigation.model.Graph;
import com.aionemu.gameserver.geoEngine.navigation.search.SearchResult;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.utils.chathandlers.AdminCommand;
import com.aionemu.gameserver.world.WorldMapInstance;
import com.aionemu.gameserver.world.geo.GeoService;

/**
 * Draws navigation searches in the client.
 */
public class NavDebug extends AdminCommand {

	public NavDebug() {
		super("navdebug", "Draws navigation routes in the client.", """
				path - Searches from your position to the selected target.
				path <destination> - Searches from your position to the destination.
				path <start> <destination> - Searches between two endpoints. Each can be me, target, or x y z. An arrow (->) is optional between them.
				path clear - Clears the path drawn by the client packet.
				""");
	}

	@Override
	protected void execute(Player admin, String... params) {
		if (params.length == 0 || !"path".equalsIgnoreCase(params[0])) {
			sendInfo(admin);
			return;
		}
		renderPath(admin, params);
	}

	private void renderPath(Player admin, String[] params) {
		if (params.length == 2 && "clear".equalsIgnoreCase(params[1])) {
			NavigationDebug.clear(admin);
			sendInfo(admin, "Rendered path cleared.");
			return;
		}

		WorldMapInstance instance = admin.getWorldMapInstance();
		int worldId = instance.getMapId();
		Graph graph = GeoService.getInstance().getNavigationGraph(worldId);
		if (graph == null) {
			sendInfo(admin, "This map has no loaded navigation graph.");
			return;
		}

		float[] start = positionOf(admin);
		float[] goal;
		if (params.length == 1) {
			goal = targetPosition(admin, instance);
		} else {
			float[] first = parseEndpoint(admin, instance, params, 1);
			int next = 1 + endpointLength(params, 1);
			if (next == params.length) {
				goal = first;
			} else {
				if ("->".equals(params[next])) {
					next++;
				}
				goal = parseEndpoint(admin, instance, params, next);
				if (next + endpointLength(params, next) != params.length) {
					throw new IllegalArgumentException("Expected two endpoints. Use me, target, or x y z.");
				}
				start = first;
			}
		}

		SearchResult route = NavigationDebug.findRoute(graph, worldId, instance.getInstanceId(), start, goal);
		if (!admin.isSpawned() || admin.getWorldMapInstance() != instance) {
			return;
		}
		int shown = NavigationDebug.render(admin, route.points());
		if (shown == 0) {
			sendInfo(admin, "No route found (" + route.status() + ").");
		} else if (shown < route.points().length) {
			sendInfo(admin, "Route " + route.status() + ". Showing the first " + shown + " of " + route.points().length + " points.");
		} else {
			sendInfo(admin, "Route " + route.status() + " with " + shown + " points.");
		}
	}

	private static float[] parseEndpoint(Player admin, WorldMapInstance instance, String[] params, int index) {
		if (index < params.length) {
			if ("me".equalsIgnoreCase(params[index])) {
				return positionOf(admin);
			}
			if ("target".equalsIgnoreCase(params[index])) {
				return targetPosition(admin, instance);
			}
			if (index + 2 < params.length) {
				return new float[]{coordinate(params[index]), coordinate(params[index + 1]), coordinate(params[index + 2])};
			}
		}
		throw new IllegalArgumentException("Expected an endpoint. Use me, target, or x y z.");
	}

	private static int endpointLength(String[] params, int index) {
		return index < params.length && ("me".equalsIgnoreCase(params[index]) || "target".equalsIgnoreCase(params[index])) ? 1 : 3;
	}

	private static float coordinate(String value) {
		float coordinate;
		try {
			coordinate = Float.parseFloat(value);
		} catch (NumberFormatException e) {
			throw new IllegalArgumentException("Invalid coordinate: " + value);
		}
		if (!Float.isFinite(coordinate)) {
			throw new IllegalArgumentException("Invalid coordinate: " + value);
		}
		return coordinate;
	}

	private static float[] targetPosition(Player admin, WorldMapInstance instance) {
		VisibleObject target = admin.getTarget();
		if (target == null || !target.isSpawned() || target.getWorldMapInstance() != instance) {
			throw new IllegalArgumentException("Select a target in your current instance.");
		}
		return positionOf(target);
	}

	private static float[] positionOf(VisibleObject object) {
		return new float[]{object.getX(), object.getY(), object.getZ()};
	}
}
