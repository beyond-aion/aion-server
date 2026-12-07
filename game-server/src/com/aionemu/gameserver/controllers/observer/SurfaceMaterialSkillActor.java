package com.aionemu.gameserver.controllers.observer;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;

import com.aionemu.gameserver.configs.main.GeoDataConfig;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.TaskId;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.templates.materials.MaterialSkill;
import com.aionemu.gameserver.model.templates.materials.MaterialTemplate;
import com.aionemu.gameserver.services.WeatherService;
import com.aionemu.gameserver.skillengine.SkillEngine;
import com.aionemu.gameserver.skillengine.model.Effect;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.ThreadPoolManager;
import com.aionemu.gameserver.world.geo.GeoService;

/**
 * Applies the skills of the terrain or mesh surface material the creature stands on (lava, fire, healing fountains, etc.).
 *
 * @see GeoService#getSkillMaterialAt(Creature)
 * @author Yeats, Neon
 */
public class SurfaceMaterialSkillActor extends ActionObserver {

	private final Creature creature;
	private final AtomicReference<Future<?>> task = new AtomicReference<>();
	private volatile int materialId;
	private volatile List<MaterialSkill> skills = Collections.emptyList();

	public SurfaceMaterialSkillActor(Creature creature) {
		super(ObserverType.MOVE, ObserverType.DEATH);
		this.creature = creature;
	}

	@Override
	public void moved() {
		int matId = GeoService.getInstance().getSkillMaterialAt(creature);
		if (materialId == matId)
			return;
		materialId = matId;
		abort();
		if (GeoDataConfig.GEO_MATERIALS_SHOWDETAILS && creature instanceof Player player && player.isStaff())
			PacketSendUtility.sendMessage(player, "Surface material: " + matId);
		MaterialTemplate template = matId == 0 ? null : DataManager.MATERIAL_DATA.getTemplate(matId);
		if (template != null) {
			skills = template.getSkills(creature);
			act();
		}
	}

	@Override
	public void died(Creature lastAttacker) {
		abort();
		materialId = 0;
	}

	private void act() {
		if (!skills.isEmpty() && !creature.getController().hasTask(TaskId.SURFACE_MATERIAL_ACTION)) {
			Future<?> t = ThreadPoolManager.getInstance().scheduleAtFixedRate(this::useSkills, 0, 1000);
			if (task.compareAndSet(null, t))
				creature.getController().addTask(TaskId.SURFACE_MATERIAL_ACTION, t);
			else // should not happen
				t.cancel(false);
		}
	}

	public void abort() {
		Future<?> t = task.getAndSet(null);
		if (t != null)
			creature.getController().cancelTaskIfPresent(TaskId.SURFACE_MATERIAL_ACTION, t);
	}

	private void useSkills() {
		if (!creature.isSpawned() || creature.isDead())
			return;
		if (creature instanceof Player player && player.isUsingFlightTransporterOrWindstream())
			return;
		int materialId = this.materialId;
		List<MaterialSkill> skills = this.skills;
		MaterialSkillUsage usage = creature.getController().getOrCreateMaterialSkillUsage();
		for (int slot = 0; slot < skills.size(); slot++) {
			MaterialSkill skill = skills.get(slot);
			if (!WeatherService.getInstance().matchesMaterialActConditions(creature, skill.getConditions())
				|| !usage.tryUse(materialId, slot, skill.getFrequency()))
				continue;
			if (GeoDataConfig.GEO_MATERIALS_SHOWDETAILS && creature instanceof Player player && player.isStaff())
				PacketSendUtility.sendMessage(player, "Surface material skill: " + skill.getId());
			SkillEngine.getInstance().applyEffectDirectly(skill.getId(), skill.getSkillLevel(), creature, creature, null, Effect.ForceType.MATERIAL_SKILL);
		}
	}
}
