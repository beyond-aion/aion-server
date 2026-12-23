package com.aionemu.gameserver.world.geo;

import java.util.List;
import java.util.concurrent.ScheduledFuture;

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

/**
 * Applies the skills of the terrain or mesh surface material a creature stands on (lava, fire, healing fountains, etc.).
 *
 * @see GeoService#getSkillMaterialAt(Creature)
 */
public class SurfaceMaterialService {

	private static final long TICK_PERIOD = 1000;

	/**
	 * Starts applying surface material skills if the creature stands on one. Called on movement; once started, the task re-checks the surface every
	 * second and cancels itself when the creature leaves the material, dies, or despawns.
	 */
	public static void check(Creature creature) {
		if (!GeoService.getInstance().worldHasSkillMaterials(creature.getWorldId())
			|| creature.getController().hasScheduledTask(TaskId.SURFACE_MATERIAL_ACTION))
			return;
		if (!creature.isSpawned() || creature.isDead() || creature instanceof Player player && player.isUsingFlightTransporterOrWindstream())
			return;
		int matId = GeoService.getInstance().getSkillMaterialAt(creature);
		if (matId == 0)
			return;
		MaterialTemplate template = DataManager.MATERIAL_DATA.getTemplate(matId);
		if (template == null)
			return;
		List<MaterialSkill> skills = template.getSkills(creature);
		if (skills.isEmpty())
			return;
		start(creature, matId, skills);
	}

	private static void start(Creature creature, int matId, List<MaterialSkill> skills) {
		SurfaceMaterialTask runner = new SurfaceMaterialTask(creature, matId, skills);
		ScheduledFuture<?> task = ThreadPoolManager.getInstance().scheduleAtFixedRate(runner, TICK_PERIOD, TICK_PERIOD);
		runner.task = task;
		if (!creature.getController().addTaskIfNotScheduled(TaskId.SURFACE_MATERIAL_ACTION, task)) {
			task.cancel(false);
			return;
		}
		if (GeoDataConfig.GEO_MATERIALS_SHOWDETAILS && creature instanceof Player player && player.isStaff())
			PacketSendUtility.sendMessage(player, "Surface material: " + matId);
		runner.applySkills(matId, skills);
	}

	private static final class SurfaceMaterialTask implements Runnable {

		private final Creature creature;
		private volatile ScheduledFuture<?> task;
		private int lastMaterialId;
		private List<MaterialSkill> skills;

		private SurfaceMaterialTask(Creature creature, int materialId, List<MaterialSkill> skills) {
			this.creature = creature;
			this.lastMaterialId = materialId;
			this.skills = skills;
		}

		@Override
		public void run() {
			if (!creature.isSpawned() || creature.isDead() || creature instanceof Player player && player.isUsingFlightTransporterOrWindstream()) {
				cancel(false);
				return;
			}
			int matId = GeoService.getInstance().getSkillMaterialAt(creature);
			if (matId == 0) {
				cancel(true);
				return;
			}
			if (matId != lastMaterialId) {
				lastMaterialId = matId;
				if (GeoDataConfig.GEO_MATERIALS_SHOWDETAILS && creature instanceof Player player && player.isStaff())
					PacketSendUtility.sendMessage(player, "Surface material: " + matId);
				MaterialTemplate template = DataManager.MATERIAL_DATA.getTemplate(matId);
				skills = template == null ? List.of() : template.getSkills(creature);
				if (skills.isEmpty()) {
					cancel(false);
					return;
				}
			}
			applySkills(matId, skills);
		}

		private void applySkills(int matId, List<MaterialSkill> skills) {
			MaterialSkillUsage usage = creature.getController().getOrCreateMaterialSkillUsage();
			for (int slot = 0; slot < skills.size(); slot++) {
				MaterialSkill skill = skills.get(slot);
				if (!WeatherService.getInstance().matchesMaterialActConditions(creature, skill.getConditions())
					|| !usage.tryUse(matId, slot, skill.getFrequency()))
					continue;
				if (GeoDataConfig.GEO_MATERIALS_SHOWDETAILS && creature instanceof Player player && player.isStaff())
					PacketSendUtility.sendMessage(player, "Surface material skill: " + skill.getId());
				SkillEngine.getInstance().applyEffectDirectly(skill.getId(), skill.getSkillLevel(), creature, creature, null, Effect.ForceType.MATERIAL_SKILL);
				if (!creature.isSpawned() || creature.isDead()) {
					cancel(false);
					return;
				}
			}
		}

		private void cancel(boolean notifyLeave) {
			ScheduledFuture<?> t = task;
			if (t != null)
				creature.getController().cancelTaskIfPresent(TaskId.SURFACE_MATERIAL_ACTION, t);
			if (notifyLeave && GeoDataConfig.GEO_MATERIALS_SHOWDETAILS && creature instanceof Player player && player.isStaff())
				PacketSendUtility.sendMessage(player, "Surface material: 0");
		}
	}
}
