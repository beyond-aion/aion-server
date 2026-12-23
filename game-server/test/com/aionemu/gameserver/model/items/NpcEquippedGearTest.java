package com.aionemu.gameserver.model.items;

import static org.junit.jupiter.api.Assertions.*;

import java.io.StringReader;

import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlRootElement;

import org.junit.jupiter.api.Test;

import com.aionemu.gameserver.dataholders.ItemData;
import com.aionemu.gameserver.dataholders.NpcData;
import com.aionemu.gameserver.utils.xml.JAXBUtil;

class NpcEquippedGearTest {

	@XmlRootElement(name = "static_data")
	private static class TestStaticData {
		@XmlElement(name = "item_templates")
		ItemData itemData;
		@XmlElement(name = "npc_templates")
		NpcData npcData;
	}

	private static final String XML = """
		<?xml version="1.0" encoding="UTF-8"?>
		<static_data>
			<item_templates>
				<item_template id="100000001" name="sword" mask="0" max_stack_count="1" item_type="NORMAL" quality="COMMON" level="1" item_group="SWORD"/>
				<item_template id="110000001" name="torso" mask="0" max_stack_count="1" item_type="NORMAL" quality="COMMON" level="1" item_group="RB_TORSO"/>
			</item_templates>
			<npc_templates>
				<npc_template npc_id="200001" name="test" level="1" race="NONE" tribe="GENERAL" npc_type="NON_ATTACKABLE" rating="NORMAL" rank="NOVICE" hp_gauge="0">
					<stats maxHp="100"/>
					<equipment>
						<item>110000001</item>
						<item>100000001</item>
						<item>100000001</item>
					</equipment>
				</npc_template>
			</npc_templates>
		</static_data>
		""";

	@Test
	void unmarshalAndLookup() throws Exception {
		TestStaticData data = JAXBUtil.deserialize(new StringReader(XML), TestStaticData.class);
		NpcEquippedGear gear = data.npcData.getNpcTemplate(200001).getEquipment();
		assertNotNull(gear);
		assertEquals(ItemSlot.MAIN_HAND.getSlotIdMask() | ItemSlot.SUB_HAND.getSlotIdMask() | ItemSlot.TORSO.getSlotIdMask(), gear.getItemsMask());
		assertEquals(3, gear.getItems().length);
		assertEquals(100000001, gear.getItem(ItemSlot.MAIN_HAND).getTemplateId());
		assertEquals(100000001, gear.getItem(ItemSlot.SUB_HAND).getTemplateId());
		assertEquals(110000001, gear.getItem(ItemSlot.TORSO).getTemplateId());
		assertNull(gear.getItem(ItemSlot.BOOTS));
		assertNull(gear.getItem(ItemSlot.MAIN_OR_SUB));
		// ascending slot order: MAIN_HAND (1), SUB_HAND (2), TORSO (8)
		assertEquals(100000001, gear.getItems()[0].getTemplateId());
		assertEquals(100000001, gear.getItems()[1].getTemplateId());
		assertEquals(110000001, gear.getItems()[2].getTemplateId());
	}
}
