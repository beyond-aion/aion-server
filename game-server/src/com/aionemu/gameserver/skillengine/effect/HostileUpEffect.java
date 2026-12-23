package com.aionemu.gameserver.skillengine.effect;

import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlType;

import com.aionemu.gameserver.controllers.observer.DeathObserver;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.skillengine.model.Effect;
import com.aionemu.gameserver.utils.ThreadPoolManager;

/**
 * @author ATracer, Yeats
 */
@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "HostileUpEffect")
public class HostileUpEffect extends EffectTemplate {

	@XmlAttribute(name = "temp_duration")
	protected int tempDuration = 0;
	@XmlAttribute(name = "temp_value")
	protected int tempValue = 0;
	@XmlAttribute(name = "temp_delta")
	protected int tempDelta = 0;

	private int tempHate = 0;

	@Override
	public void applyEffect(Effect effect) {
		Creature effected = effect.getEffected();
		if (effected instanceof Npc) {
			int temp = tempHate > 0 && tempDuration > 0 && tempDuration < 3_600_000 ? tempHate : 0;
			effected.getAggroList().addHate(effect.getEffector(), effect.getTauntHate() + temp);
			if (temp > 0) {
				AtomicReference<DeathObserver> observerRef = new AtomicReference<>();
				ScheduledFuture<?> task = ThreadPoolManager.getInstance().schedule(() -> {
					effected.getAggroList().addHate(effect.getEffector(), -temp);
					effect.getEffector().getObserveController().removeObserver(observerRef.get());
				}, tempDuration);
				observerRef.set(new DeathObserver(_ -> task.cancel(false)));
				effect.getEffector().getObserveController().attach(observerRef.get());
			}
		}
	}

	@Override
	public void calculate(Effect effect) {
		if (!super.calculate(effect, null, null))
			return;
		effect.setTauntHate(calculateBaseValue(effect));
		tempHate = tempValue + tempDelta * effect.getSkillLevel();
	}
}
