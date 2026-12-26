package com.aionemu.gameserver.questEngine.handlers.models.xmlQuest.operations;

import java.util.List;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlElements;
import jakarta.xml.bind.annotation.XmlType;

import com.aionemu.gameserver.questEngine.model.QuestEnv;

@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "QuestOperations", propOrder = { "operations" })
public class QuestOperations {

	@XmlElements({ @XmlElement(name = "take_item", type = TakeItemOperation.class), @XmlElement(name = "npc_dialog", type = NpcDialogOperation.class),
		@XmlElement(name = "set_quest_status", type = SetQuestStatusOperation.class), @XmlElement(name = "give_item", type = GiveItemOperation.class),
		@XmlElement(name = "start_quest", type = StartQuestOperation.class), @XmlElement(name = "npc_use", type = ActionItemUseOperation.class),
		@XmlElement(name = "set_quest_var", type = SetQuestVarOperation.class),
		@XmlElement(name = "collect_items", type = CollectItemQuestOperation.class),
		@XmlElement(name = "spawn_npc", type = SpawnNpcOperation.class), @XmlElement(name = "add_timer", type = AddTimerOperation.class),
		@XmlElement(name = "teleport", type = TeleportOperation.class),
		@XmlElement(name = "play_cutscene", type = PlayCutsceneOperation.class) })
	protected List<QuestOperation> operations;
	@XmlAttribute
	protected Boolean override;

	public boolean isOverride() {
		if (override == null) {
			return true;
		} else {
			return override;
		}
	}

	public boolean operate(QuestEnv env) {
		// A refused operation already handled the event. Don't fall through to another dialog or handler.
		return !runOperations(env) || isOverride();
	}

	boolean runOperations(QuestEnv env) {
		if (operations != null) {
			for (QuestOperation operation : operations) {
				if (!operation.doOperate(env))
					return false;
			}
		}
		return true;
	}
}
