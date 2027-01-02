package com.aionemu.gameserver.network.aion.clientpackets;

import java.util.HashSet;
import java.util.Set;

import com.aionemu.gameserver.GameServer;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.AionClientPacket;
import com.aionemu.gameserver.services.craft.CraftService;
import com.aionemu.gameserver.skillengine.task.CraftingTask;
import com.aionemu.gameserver.utils.PositionUtil;

/**
 * Sent to start crafting or morphing. The client cancels a running attempt by sending the same packet with all fields set to zero.
 * 
 * @author Mr. Poke
 */
public class CM_CRAFT extends AionClientPacket {

	private static final int TOOL_TYPE_MASK = 0x7F; // the highest bit is set in every start request
	private static final int TOOL_TYPE_NONE = 1; // morphing, all other crafts need a tool in the world (type 0)

	private int toolType;
	private int toolTemplateId; // morphing has a template ID too, but no object
	private int recipeId;
	private int toolObjectId;
	private boolean useBoostTool;
	private final Set<Integer> materialItemIds = new HashSet<>();

	@Override
	protected void readImpl() {
		toolType = readUC() & TOOL_TYPE_MASK;
		toolTemplateId = readD();
		recipeId = readD();
		toolObjectId = readD();
		int materialCount = readUH();
		useBoostTool = readUC() != 0;
		for (int i = 0; i < materialCount; i++) {
			materialItemIds.add(readD());
			readQ(); // how many of them the player owns, the server checks the inventory itself
		}
	}

	@Override
	protected void runImpl() {
		Player player = getConnection().getActivePlayer();

		if (player == null || !player.isSpawned())
			return;
		if (toolTemplateId == 0) {
			if (player.getInteractionTask() instanceof CraftingTask craftingTask)
				craftingTask.cancel();
			return;
		}
		if (GameServer.isShuttingDownSoon()) // stop crafting to avoid unnecessary material loss 
			return;

		if (toolType != TOOL_TYPE_NONE) {
			VisibleObject tool = player.getKnownList().getObject(toolObjectId);
			if (tool == null || !PositionUtil.isInRange(player, tool, 10) || tool.getObjectTemplate().getTemplateId() != toolTemplateId)
				return;
		}

		CraftService.startCrafting(player, recipeId, toolObjectId, useBoostTool, materialItemIds);
	}
}
