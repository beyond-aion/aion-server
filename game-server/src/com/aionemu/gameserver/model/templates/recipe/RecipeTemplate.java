package com.aionemu.gameserver.model.templates.recipe;

import java.util.Collections;
import java.util.List;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlType;

import com.aionemu.gameserver.model.Race;
import com.aionemu.gameserver.model.skill.PlayerSkillEntry;
import com.aionemu.gameserver.model.templates.L10n;

/**
 * @author ATracer
 */
@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "RecipeTemplate")
public class RecipeTemplate implements L10n {

	@XmlElement(name = "components_data")
	protected List<ComponentsData> componentsData;
	@XmlElement(name = "comboproduct")
	protected List<ComboProduct> comboproduct;
	@XmlAttribute(name = "max_production_count")
	protected Integer maxProductionCount;
	@XmlAttribute(name = "craft_delay_time")
	protected Integer craftDelayTime;
	@XmlAttribute(name = "craft_delay_id")
	protected Integer craftDelayId;
	@XmlAttribute
	protected int quantity;
	@XmlAttribute
	protected int productid;
	@XmlAttribute
	protected int autolearn;
	@XmlAttribute
	protected int dp;
	@XmlAttribute
	protected int skillpoint;
	@XmlAttribute
	protected Race race;
	@XmlAttribute
	protected int skillid;
	@XmlAttribute
	protected int itemid;
	@XmlAttribute
	protected int nameid;
	@XmlAttribute
	protected int id;
	@XmlAttribute(name = "max_success")
	protected int maxSuccess;
	@XmlAttribute(name = "max_failure")
	protected int maxFailure;
	@XmlAttribute
	protected Integer difficulty;

	public List<ComponentsData> getComponents() {
		return componentsData == null ? Collections.<ComponentsData> emptyList() : componentsData;
	}

	/**
	 * @return The product of the given combo (starting with 1), null if the recipe has less combos
	 */
	public ComboProduct getComboProduct(int num) {
		return comboproduct == null || num > comboproduct.size() ? null : comboproduct.get(num - 1);
	}

	public Integer getQuantity() {
		return quantity;
	}

	public Integer getProductId() {
		return productid;
	}

	/**
	 * @return The product after the given number of successful combos
	 */
	public int getProductId(int critCount) {
		return critCount == 0 ? productid : getComboProduct(critCount).getItemId();
	}

	public int getAutoLearn() {
		return autolearn;
	}

	public Integer getDp() {
		return dp;
	}

	public Integer getSkillpoint() {
		return skillpoint;
	}

	/**
	 * @return The skill level the progress is calculated with, few recipes are easier than the skill level they require
	 */
	public int getDifficulty() {
		return difficulty == null ? skillpoint : difficulty;
	}

	public int getMaxSuccess() {
		return maxSuccess;
	}

	public int getMaxFailure() {
		return maxFailure;
	}

	public Race getRace() {
		return race;
	}

	public Integer getSkillId() {
		return skillid;
	}

	public boolean isMorph() {
		return skillid == PlayerSkillEntry.MORPH_SKILL_ID;
	}

	public Integer getItemId() {
		return itemid;
	}

	@Override
	public int getL10nId() {
		return nameid;
	}

	public Integer getId() {
		return id;
	}

	public Integer getMaxProductionCount() {
		return maxProductionCount;
	}

	public Integer getCraftDelayTime() {
		return craftDelayTime;
	}

	public Integer getCraftDelayId() {
		return craftDelayId;
	}
}
