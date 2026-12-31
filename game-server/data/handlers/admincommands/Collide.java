package admincommands;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.geoEngine.collision.CollisionResult;
import com.aionemu.gameserver.geoEngine.collision.CollisionResults;
import com.aionemu.gameserver.geoEngine.math.Vector3f;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.templates.npc.NpcTemplate;
import com.aionemu.gameserver.network.aion.serverpackets.SM_DEBUG_PUT_BEACON;
import com.aionemu.gameserver.network.aion.serverpackets.SM_RENDER_PATH;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.utils.ChatUtil;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.utils.chathandlers.AdminCommand;
import com.aionemu.gameserver.world.geo.GeoService;

/**
 * @author Rolandas
 */
public class Collide extends AdminCommand {

	public Collide() {
		super("collide", "Geo debugging tool.", """
			 - Shows collisions between you and your target.
			ground - Renders ground collisions around you or your target.
			ground <0-20> - Renders ground collisions around you or your target with the specified radius.
			""");
	}

	@Override
	public void execute(Player admin, String... params) {
		PacketSendUtility.sendPacket(admin, SM_DEBUG_PUT_BEACON.clearAll());
		PacketSendUtility.sendPacket(admin, new SM_RENDER_PATH(List.of()));
		if (params.length > 0 && "ground".equalsIgnoreCase(params[0])) {
			Float radius = params.length >= 2 ? Float.parseFloat(params[1]) : null;
			if (radius != null && (radius < 0 || radius > 20))
				throw new IllegalArgumentException("Radius must be between 0 and 20");
			collideWithGround(admin, radius);
			return;
		}
		VisibleObject target = admin.getTarget();
		if (target == null || admin.equals(target)) {
			if (admin.equals(target))
				PacketSendUtility.sendPacket(admin, SM_SYSTEM_MESSAGE.STR_INVALID_TARGET());
			else
				sendInfo(admin);
			return;
		}

		float targetX = target.getX();
		float targetY = target.getY();
		float targetCheckZ = target.getZ() + getZCheckOffset(target);
		float adminCheckZ = admin.getZ() + getZCheckOffset(admin);

		StringBuilder msg = new StringBuilder();
		List<Vector3f> vertices = new ArrayList<>();
		vertices.add(new Vector3f(admin.getX(), admin.getY(), adminCheckZ));

		CollisionResults results = GeoService.getInstance().getCollisions(admin, adminCheckZ, targetX, targetY, targetCheckZ);
		msg.append(GeoService.getInstance().canSee(admin, target) ? "Your target is in sight.\n" : "Your target is not in sight.\n");
		if (results.size() == 0) {
			msg.append("No collisions found between you and your target.");
		} else {
			msg.append("Found ").append(results.size()).append(" collisions between you and ")
				.append(target instanceof Player p ? ChatUtil.charName(p) : target.getObjectTemplate().getL10n())
				.append(":");
			for (CollisionResult result : results) {
				vertices.add(result.getContactPoint());
				msg.append('\n').append(formatCollision(admin, result));
			}
		}
		vertices.add(new Vector3f(targetX, targetY, targetCheckZ));

		checkGround(admin, target, msg);
		PacketSendUtility.sendPacket(admin, new SM_RENDER_PATH(vertices));
		sendInfo(admin, msg.toString());
	}

	private static void checkGround(Player admin, VisibleObject target, StringBuilder msg) {
		float upperZ = target.getZ() + target.getObjectTemplate().getBoundRadius().getUpper();
		CollisionResults groundResults = GeoService.getInstance().getCollisions(target, upperZ, target.getX(), target.getY(), target.getZ() - 0.1f);
		List<CollisionResult> unexpectedGroundCollisions = new ArrayList<>();
		for (CollisionResult result : groundResults) {
			Vector3f pt = result.getContactPoint();
			if (pt.z > target.getZ() + 0.1f)
				unexpectedGroundCollisions.add(result);
		}
		if (!unexpectedGroundCollisions.isEmpty()) {
			msg.append("\nUnexpected ground collisions:");
			for (CollisionResult result : unexpectedGroundCollisions)
				msg.append('\n').append(formatCollision(admin, result));
		} else if (groundResults.size() == 0 && (target.getSpawn() == null || !target.getSpawn().isAerialSpawn())) {
			float groundZ = GeoService.getInstance().getZ(target, target.getZ(), 0f);
			if (Float.isNaN(groundZ)) {
				msg.append("\nTarget is not touching the ground.");
			} else {
				msg.append("\nTarget is ").append(String.format(Locale.ROOT, "%.2f", target.getZ() - groundZ)).append("m above the ground.");
			}
		}
	}

	private void collideWithGround(Player admin, Float radius) {
		VisibleObject target = admin.getTarget() != null ? admin.getTarget() : admin;
		StringBuilder sb = new StringBuilder();
		checkGround(admin, target, sb);
		float centerX = target.getX();
		float centerY = target.getY();
		float startZ = target.getZ() + target.getObjectTemplate().getBoundRadius().getUpper() + 1f;
		float r = radius == null ? target.getObjectTemplate().getBoundRadius().getMaxOfFrontAndSide() + 2f : radius;
		float radiusSq = r * r;
		int range = (int) r;
		int count = 0;
		for (int dx = -range; dx <= range; dx++) {
			for (int dy = -range; dy <= range; dy++) {
				if (dx * dx + dy * dy > radiusSq)
					continue;
				float x = centerX + dx;
				float y = centerY + dy;
				float z = GeoService.getInstance().getZ(target.getWorldId(), x, y, startZ, 0f, target.getInstanceId());
				if (!Float.isNaN(z)) {
					PacketSendUtility.sendPacket(admin, new SM_DEBUG_PUT_BEACON(x, y, z, 1f));
					count++;
				}
			}
		}
		String targetName = target.equals(admin) ? "you" : target instanceof Player p ? ChatUtil.charName(p) : target.getObjectTemplate().getL10n();
		if (count == 1)
			sendInfo(admin, "Rendered a ground marker below %s.%s".formatted(targetName, sb));
		else
			sendInfo(admin, "Rendered %d ground markers around %s.%s".formatted(count, targetName, sb));
	}

	private static String formatCollision(Player admin, CollisionResult result) {
		Vector3f pt = result.getContactPoint();
		double distance = PositionUtil.getDistance(admin, pt.x, pt.y, pt.z);
		String mesh = result.getGeometry() == null ? "terrain" : result.getGeometry().getName();
		return String.format(Locale.ROOT, "(%.2f, %.2f, %.2f) %.1fm: %s", pt.x, pt.y, pt.z, distance, mesh);
	}

	private static float getZCheckOffset(VisibleObject object) {
		float height = object.getObjectTemplate().getBoundRadius().getUpper();
		if (object instanceof Player p && p.isTransformed() && p.getTransformModel().cantMove()) {
			NpcTemplate t = DataManager.NPC_DATA.getNpcTemplate(p.getTransformModel().getModelId());
			if (t != null)
				return t.getBoundRadius().getUpper();
		}
		return height > 2.5f ? height / 2 : 1.25f;
	}
}
