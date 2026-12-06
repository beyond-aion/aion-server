package com.aionemu.gameserver.controllers.observer;

import java.util.Collections;

import com.aionemu.gameserver.configs.main.GeoDataConfig;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.geoEngine.collision.CollisionIntention;
import com.aionemu.gameserver.geoEngine.collision.CollisionResults;
import com.aionemu.gameserver.model.TaskId;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.templates.materials.MaterialTemplate;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.world.geo.GeoService;

/**
 * Applies the skills of the terrain or mesh surface material the creature stands on (lava, fire, healing fountains, etc.).
 * 
 * @see GeoService#getSkillMaterialAt(Creature)
 */
public class SurfaceMaterialSkillActor extends AbstractMaterialSkillActor {

	public SurfaceMaterialSkillActor(Creature creature) {
		super(creature, null, CollisionIntention.MATERIAL.getId(), CheckType.TOUCH, TaskId.SURFACE_MATERIAL_ACTION, 0, Collections.emptyList());
	}

	@Override
	public void onMoved(CollisionResults collisionResults) {
	}

	@Override
	public void died(Creature creature) {
		super.died(creature);
		materialId = 0;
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
}
