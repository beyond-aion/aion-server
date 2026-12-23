package com.aionemu.gameserver.services.teleport;

import java.util.concurrent.ScheduledFuture;

import com.aionemu.gameserver.controllers.observer.ActionObserver;
import com.aionemu.gameserver.controllers.observer.ItemUseObserver;
import com.aionemu.gameserver.controllers.observer.ObserverType;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.Race;
import com.aionemu.gameserver.model.TaskId;
import com.aionemu.gameserver.model.gameobjects.player.CustomPlayerState;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.templates.hotspot.HotspotTemplate;
import com.aionemu.gameserver.network.aion.serverpackets.SM_HOTSPOT;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.services.item.ItemPacketService.ItemUpdateType;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.utils.ThreadPoolManager;
import com.aionemu.gameserver.utils.audit.AuditLogger;

/**
 * @author ViAl
 */
public final class HotspotTeleport {

	private static final int CAST_MILLIS = 10_000;
	private static final int BUSY_MILLIS = 10_000;
	private static final int COOLDOWN_SECONDS = 600;

	private final Player player;
	private ActionObserver cast;
	private ScheduledFuture<?> timer;
	private long busyUntil;

	public HotspotTeleport(Player player) {
		this.player = player;
	}

	public void sendCooldown() {
		PacketSendUtility.sendPacket(player, SM_HOTSPOT.cooldown(remainingSeconds()));
	}

	public synchronized void resetCooldown() {
		player.getCommonData().setHotspotCooldownEnd(0);
		sendCooldown();
	}

	public boolean hasCooldown() {
		return remainingSeconds() > 0;
	}

	public synchronized boolean isCasting() {
		return cast != null;
	}

	private int remainingSeconds() {
		return (int) Math.max(0, player.getCommonData().getHotspotCooldownEnd() - System.currentTimeMillis() / 1000);
	}

	public synchronized void start(int locId, long kinah) {
		if (cast != null)
			return;
		HotspotTemplate hotspot = DataManager.HOTSPOT_DATA.getHotspotTemplateById(locId);
		if (hotspot == null) {
			AuditLogger.log(player, "tried to use invalid hotspot " + locId);
			return;
		}
		if (player.getInventory().getKinah() < kinah) {
			AuditLogger.log(player, "tried to use hotspot " + locId + " with insufficient kinah: " + kinah);
			return;
		}
		if (!canUse(hotspot, kinah))
			return;

		startCast(locId, new ActionObserver(ObserverType.MOVE) {
			@Override
			public void moved() {
				cancelCast(this);
			}
		}, () -> finish(hotspot, kinah));
	}

	// Custom maps share the cast animation and cancel button, but use item interruption rules.
	public synchronized void startCustomCast(int locId, Runnable onComplete) {
		if (cast != null)
			return;
		startCast(locId, new ItemUseObserver(player) {
			@Override
			protected void onAbort() {
				cancelCast(this);
			}
		}, onComplete);
	}

	private void startCast(int locId, ActionObserver observer, Runnable onComplete) {
		cast = observer;
		player.getObserveController().addObserver(observer);
		timer = ThreadPoolManager.getInstance().schedule(() -> completeCast(observer, onComplete), CAST_MILLIS);
		PacketSendUtility.broadcastPacket(player, SM_HOTSPOT.start(player.getObjectId(), locId), true);
	}

	public synchronized void cancel() {
		if (cast != null)
			cancelCast(cast);
	}

	private synchronized void cancelCast(ActionObserver observer) {
		if (cast != observer)
			return;
		player.getObserveController().removeObserver(observer);
		cast = null;
		timer.cancel(false);
		timer = null;
		broadcastCancel();
	}

	private synchronized void completeCast(ActionObserver observer, Runnable onComplete) {
		// An old timer or observer may still be running when the next cast starts.
		if (cast != observer)
			return;
		player.getObserveController().removeObserver(observer);
		cast = null;
		timer = null;
		onComplete.run();
	}

	/**
	 * Blocks map teleports for 10 seconds: after an attack or hostile skill of the player, any attack or hostile skill on him, a hit that cost HP
	 * or MP, and the start of a craft. A block that starts during the cast fails it on completion, but the cast bar stays up until the timer
	 * expires.
	 */
	public synchronized void blockUse() {
		busyUntil = System.currentTimeMillis() + BUSY_MILLIS;
	}

	/**
	 * Lifts the block after the player was moved somewhere else or revived.
	 */
	public synchronized void clearBlock() {
		busyUntil = 0;
	}

	private void broadcastCancel() {
		PacketSendUtility.broadcastPacket(player, SM_HOTSPOT.cancel(player.getObjectId()), true);
	}

	/**
	 * Damage and the player's own attacks end the cast right away. An attack or hostile skill that did no damage (a miss, a hit absorbed by a shield,
	 * a resisted debuff) still blocks the teleport, so the cast fails here.
	 */
	private void finish(HotspotTemplate hotspot, long kinah) {
		if (!canUse(hotspot, kinah)) {
			broadcastCancel();
			return;
		}
		if (!player.getInventory().tryDecreaseKinah(kinah, ItemUpdateType.DEC_KINAH_FLY)) {
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_NOT_ENOUGH_MONEY());
			broadcastCancel();
			return;
		}

		// The GM panel has no button for map cooldowns, so the skill cooldown toggle covers them.
		int cooldown = player.isInCustomState(CustomPlayerState.NO_SKILL_COOLDOWN_MODE) ? 0 : COOLDOWN_SECONDS;
		if (cooldown > 0)
			player.getCommonData().setHotspotCooldownEnd(System.currentTimeMillis() / 1000 + cooldown);
		PacketSendUtility.broadcastPacket(player, SM_HOTSPOT.complete(player.getObjectId(), hotspot.getId(), cooldown), true);
		TeleportService.scheduleHotspotTeleport(player, hotspot);
	}

	private boolean canUse(HotspotTemplate hotspot, long kinah) {
		if (player.getWorldId() != hotspot.getWorldId() || hotspot.getRace() != Race.PC_ALL && player.getRace() != hotspot.getRace()) {
			AuditLogger.log(player, "is in the wrong world or has the wrong race for hotspot " + hotspot.getId());
			return false;
		}
		var connection = player.getClientConnection();
		if (connection == null || connection.isClosing() || player.isDeadOrDoomed() || player.isCasting()
			|| player.isInCustomState(CustomPlayerState.WATCHING_CUTSCENE)
			|| player.getMoveController().isInMove() || player.getController().hasScheduledTask(TaskId.ITEM_USE)
			|| player.getController().hasScheduledTask(TaskId.SKILL_USE)
			|| System.currentTimeMillis() <= busyUntil || hasCooldown() || !TeleportService.canRelocateOnMap(player))
			return false;

		double distance = PositionUtil.getDistance(player, hotspot.getX(), hotspot.getY(), hotspot.getZ());
		if (!isValidPrice(hotspot.getPrice(), distance, kinah)) {
			AuditLogger.log(player, "sent invalid price " + kinah + " for hotspot " + hotspot.getId() + " at distance " + distance);
			return false;
		}
		return true;
	}

	static boolean isValidPrice(long basePrice, double distance, long kinah) {
		float distancePrice = basePrice / 1000f;
		int meters = (int) (float) distance;
		long price = (long) (basePrice + meters * distancePrice);
		return kinah >= 0 && Math.abs(price - kinah) <= (int) (distancePrice * 10);
	}
}
