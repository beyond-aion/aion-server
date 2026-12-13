package com.aionemu.gameserver.skillengine.effect;

import java.util.concurrent.ScheduledFuture;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlType;

import com.aionemu.gameserver.ai.NpcAI;
import com.aionemu.gameserver.ai.manager.EmoteManager;
import com.aionemu.gameserver.configs.main.GeoDataConfig;
import com.aionemu.gameserver.model.EmotionType;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.gameobjects.state.CreatureState;
import com.aionemu.gameserver.model.stats.container.StatEnum;
import com.aionemu.gameserver.network.aion.serverpackets.SM_EMOTION;
import com.aionemu.gameserver.network.aion.serverpackets.SM_POSITION;
import com.aionemu.gameserver.skillengine.model.Effect;
import com.aionemu.gameserver.taskmanager.tasks.CreatureMoveNotifier;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.ThreadPoolManager;

/**
 * @author Yeats, SVDNESS
 */
@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "ConfuseEffect")
public class ConfuseEffect extends EffectTemplate {

	@Override
	public AbnormalState getAbnormalState() {
		return AbnormalState.CONFUSE;
	}

	@Override
	public void applyEffect(Effect effect) {
		Creature effected = effect.getEffected();
		effected.getEffectController().removeHideEffects();

		if (effected instanceof Player && ((Player) effected).isInGlidingState()) {
			((Player) effected).getFlyController().onStopGliding();
		}
		effect.addToEffectedController();
	}

	@Override
	public void calculate(Effect effect) {
		super.calculate(effect, StatEnum.CONFUSE_RESISTANCE, null);
	}

	@Override
	public void startEffect(Effect effect) {
		final Creature effector = effect.isReflected() ? effect.getOriginalEffected() : effect.getEffector();
		final Creature effected = effect.getEffected();
		NpcAI npcAI = effected instanceof Npc && effected.getAi() instanceof NpcAI ai ? ai : null;
		effect.setAbnormal(AbnormalState.CONFUSE);
		effected.getEffectController().setAbnormal(AbnormalState.CONFUSE);
		if (npcAI != null) {
			npcAI.interruptForCrowdControl(effector);
			npcAI.getWorkQueue().run(() -> EmoteManager.emoteStartAttacking(npcAI.getOwner(), effector));
		} else {
			effected.getController().cancelCurrentSkill(effector);
			effected.getMoveController().abortMove();
			if (effected instanceof Player player && player.isInState(CreatureState.WALK_MODE)) {
				player.unsetState(CreatureState.WALK_MODE);
				PacketSendUtility.broadcastPacket(player, new SM_EMOTION(player, EmotionType.RUN), true);
			}
		}
		if (GeoDataConfig.FEAR_ENABLE) {
			ScheduledFuture<?> confuseTask = ThreadPoolManager.getInstance().scheduleAtFixedRate(new ConfuseTask(effect, effected), 0, 1000);
			effect.setPeriodicTask(confuseTask, position);
		}
	}

	@Override
	public void endEffect(Effect effect) {
		Creature effected = effect.getEffected();
		effected.getEffectController().unsetAbnormal(AbnormalState.CONFUSE);
		if (effected instanceof Npc && effected.getAi() instanceof NpcAI npcAI)
			npcAI.onFearOrConfuseEffectEnded();
		else {
			if (!effected.getEffectController().isUnderFear() && !effected.getEffectController().isConfused())
				effected.getMoveController().abortMove();
			if (!(effected instanceof Npc)) {
				effected.updateKnownlist();
				CreatureMoveNotifier.notifyMove(effected);
			}
		}
		boolean survivingNpcRestriction = effected instanceof Npc && effected.getAi() instanceof NpcAI
			&& (effected.getEffectController().isUnderFear() || effected.getEffectController().isConfused());
		if (!survivingNpcRestriction) {
			if (effected instanceof Npc npc)
				npc.getMoveController().broadcastPositionSnapshot(); // the position packet forgets what the clients were told, see NpcMoveController
			else
				PacketSendUtility.broadcastPacketAndReceive(effected, new SM_POSITION(effected));
		}
	}
}
