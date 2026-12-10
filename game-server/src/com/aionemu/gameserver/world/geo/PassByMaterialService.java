package com.aionemu.gameserver.world.geo;

import com.aionemu.gameserver.configs.main.GeoDataConfig;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.geoEngine.scene.Geometry;
import com.aionemu.gameserver.model.Race;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Summon;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.siege.SiegeLocation;
import com.aionemu.gameserver.model.siege.SiegeRace;
import com.aionemu.gameserver.model.templates.materials.MaterialSkill;
import com.aionemu.gameserver.model.templates.materials.MaterialTemplate;
import com.aionemu.gameserver.services.ShieldService;
import com.aionemu.gameserver.skillengine.SkillEngine;
import com.aionemu.gameserver.skillengine.model.Effect;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.world.WorldMapType;

/**
 * Applies the skills of the {@link com.aionemu.gameserver.geoEngine.models.GeoMap#isPassByMaterial pass-by materials} to creatures passing through
 * them. This is checked on every move of players and summoned pets, flying or not, and acts once per pass. Standing inside does nothing. Other
 * creatures pass through freely. The skills apply to whoever passes, regardless of the target of the material's skill.
 * <ul>
 * <li>11: Fortress shields apply the fortress' shield skill to players and pets of other races while the shield is up during a siege.</li>
 * <li>13: Applies its skill to anyone.</li>
 * <li>14, 15: The fields around the Elyos and Asmodian start areas in the Abyss apply their skill to enemy players and their summoned pets.
 * Players can also be hit without crossing the field, on a move inside the enemy start area, once per life.</li>
 * <li>16: The flame gate around the Abyss core applies its skill to anyone.</li>
 * </ul>
 * Summoned pets have the race of their master, so a pet passes the shield of its master's race like its master does.
 *
 * @author Birthright
 */
public class PassByMaterialService {

	private static final String LIGHT_START_AREA = "AB1_RACERESTRICTAREA_LIGHT_400010000";
	private static final String DARK_START_AREA = "AB1_RACERESTRICTAREA_DARK_400010000";

	/**
	 * Called after the creature moved from the given position to its current one.
	 */
	public static void onMove(Creature creature, float fromX, float fromY, float fromZ) {
		if (!isAffected(creature) || creature.isDead() || !GeoService.getInstance().worldHasPassByMaterials(creature.getWorldId()))
			return;
		Geometry geometry = GeoService.getInstance().findPassByMaterialGeometry(creature, fromX, fromY, fromZ);
		int materialId = geometry == null ? 0 : geometry.getMaterialId();
		if (creature instanceof Player player && !player.getController().isHitByAbyssDefense())
			materialId = findStartAreaMaterial(player, materialId);
		if (materialId == 0)
			return;
		if (GeoDataConfig.GEO_MATERIALS_SHOWDETAILS && creature instanceof Player player && player.isStaff())
			PacketSendUtility.sendMessage(player, "Passed material " + materialId + (geometry == null ? "" : " of " + geometry.getName()));
		switch (materialId) {
			case 11 -> applyShieldSkill(creature, geometry);
			case 14 -> applyStartAreaSkill(creature, materialId, Race.ASMODIANS);
			case 15 -> applyStartAreaSkill(creature, materialId, Race.ELYOS);
			default -> applyMaterialSkills(creature, materialId);
		}
	}

	private static boolean isAffected(Creature creature) {
		return creature instanceof Player || creature instanceof Summon summon && summon.isPet();
	}

	/**
	 * @return The material of the start area the player is in if it's the other race's one, otherwise the given material ID.
	 */
	private static int findStartAreaMaterial(Player player, int materialId) {
		if (player.getWorldId() != WorldMapType.RESHANTA.getId())
			return materialId;
		String startArea = player.getRace() == Race.ASMODIANS ? LIGHT_START_AREA : DARK_START_AREA;
		if (player.getPosition().getMapRegion().isInsideZone(startArea, player.getX(), player.getY(), player.getZ()))
			return player.getRace() == Race.ASMODIANS ? 14 : 15;
		return materialId;
	}

	private static void applyShieldSkill(Creature creature, Geometry geometry) {
		SiegeLocation fortress = ShieldService.getInstance().findSiegeLocation(geometry);
		if (fortress == null || !fortress.isVulnerable() || !fortress.isUnderShield() || fortress.getRace() == SiegeRace.getByRace(creature.getRace()))
			return;
		int skillId = fortress.getTemplate().getShieldSkillId();
		if (skillId == 0)
			return;
		if (creature instanceof Player player)
			player.getController().setHitByAbyssDefense(true); // before the skill, its death resets it
		SkillEngine.getInstance().applyEffectDirectly(skillId, 1, creature, creature, null, Effect.ForceType.MATERIAL_SKILL);
	}

	private static void applyStartAreaSkill(Creature creature, int materialId, Race affectedRace) {
		if (creature.getRace() != affectedRace)
			return;
		if (creature instanceof Player player)
			player.getController().setHitByAbyssDefense(true); // before the skill, its death resets it
		applyMaterialSkills(creature, materialId);
	}

	private static void applyMaterialSkills(Creature creature, int materialId) {
		MaterialTemplate template = DataManager.MATERIAL_DATA.getTemplate(materialId);
		if (template == null)
			return;
		for (MaterialSkill skill : template.getSkills())
			SkillEngine.getInstance().applyEffectDirectly(skill.getId(), skill.getSkillLevel(), creature, creature, null, Effect.ForceType.MATERIAL_SKILL);
	}
}
