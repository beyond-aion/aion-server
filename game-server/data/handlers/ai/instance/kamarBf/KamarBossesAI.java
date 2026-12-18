package ai.instance.kamarBf;

import com.aionemu.gameserver.ai.AIName;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.utils.PacketSendUtility;

import ai.AggressiveNpcAI;

/**
 * @author Cheatkiller
 */
@AIName("kamar_bosses")
public class KamarBossesAI extends AggressiveNpcAI {

	private Npc flag;
	private long lastHitMessageMillis;

	public KamarBossesAI(Npc owner) {
		super(owner);
	}

	@Override
	protected void handleAttack(Creature creature) {
		super.handleAttack(creature);
		// Approx 30s
		if (System.currentTimeMillis() - lastHitMessageMillis < 30000)
			return;
		lastHitMessageMillis = System.currentTimeMillis();
		switch (getOwner().getNpcId()) {
			case 233321, 233322, 233323:
				PacketSendUtility.broadcastToMap(getOwner(), 1401845);
				break;
			case 233327, 233329:
				PacketSendUtility.broadcastToMap(getOwner(), 1401848);
				break;
			case 233328, 233330:
				PacketSendUtility.broadcastToMap(getOwner(), 1401850);
				break;

		}
	}

	@Override
	protected void handleSpawned() {
		super.handleSpawned();
		switch (getOwner().getNpcId()) {
			case 233321, 233322, 233323:
			case 233324, 233325, 233326:
				flag = (Npc) spawn(801956, getOwner().getX(), getOwner().getY(), getOwner().getZ(), (byte) 0);
				break;
			case 233327, 233329:
				flag = (Npc) spawn(801957, getOwner().getX(), getOwner().getY(), getOwner().getZ(), (byte) 0);
				break;
			case 233328, 233330:
				flag = (Npc) spawn(801958, getOwner().getX(), getOwner().getY(), getOwner().getZ(), (byte) 0);
				break;

		}
	}

	@Override
	protected void handleDespawned() {
		super.handleDespawned();
		if (flag != null)
			flag.getController().delete();
	}

	@Override
	protected void handleDied() {
		super.handleDied();
		switch (getOwner().getNpcId()) {
			case 233321, 233322, 233323:
				PacketSendUtility.broadcastToMap(getOwner(), 1401846);
				break;
			case 233327, 233329:
				PacketSendUtility.broadcastToMap(getOwner(), 1401849);
				break;
			case 233328, 233330:
				PacketSendUtility.broadcastToMap(getOwner(), 1401851);
				break;

		}
		if (flag != null)
			flag.getController().delete();
	}

}
