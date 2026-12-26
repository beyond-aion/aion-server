package com.aionemu.gameserver.network.aion.clientpackets;

import java.util.Set;

import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.model.gameobjects.player.CustomPlayerState;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.AionClientPacket;
import com.aionemu.gameserver.network.aion.serverpackets.SM_PLAY_MOVIE.MovieType;
import com.aionemu.gameserver.network.aion.serverpackets.SM_PLAY_MOVIE.ShareMode;
import com.aionemu.gameserver.questEngine.QuestEngine;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.utils.audit.AuditLogger;

/**
 * Returns data sent in {@link com.aionemu.gameserver.network.aion.serverpackets.SM_PLAY_MOVIE} after the cutscene has finished or is skipped,
 * or at once if the client did not show it because another one was playing.
 * 
 * @author MrPoke
 */
public class CM_PLAY_MOVIE_END extends AionClientPacket {

	private MovieType movieType;
	private int targetObjectId;
	private int questId;
	private int movieId;
	private ShareMode shareMode;
	private boolean notShown;

	@Override
	protected void readImpl() {
		movieType = MovieType.fromId(readC());
		targetObjectId = readD();
		questId = readD();
		movieId = readD();
		shareMode = ShareMode.fromId(readC()); // as the server sent it
		notShown = readC() == 1; // the client was still playing another cutscene
	}

	@Override
	protected void runImpl() {
		Player player = getConnection().getActivePlayer();
		if (!player.isInCustomState(CustomPlayerState.WATCHING_CUTSCENE)) {
			// the client automatically plays movies when reading certain books (3: 730079/730091, 4: 730092, 5: 730085)
			Set<Integer> bookMovieIds = movieType == MovieType.MOVIE ? Set.of(3, 4, 5) : Set.of();
			if (questId != 0 || !bookMovieIds.contains(movieId))
				AuditLogger.log(player, "sent " + getPacketName() + " for cutscene " + movieId + " that wasn't sent by the server");
			return;
		}
		if (!notShown) // otherwise it belongs to the cutscene that still plays
			player.unsetCustomState(CustomPlayerState.WATCHING_CUTSCENE);
		VisibleObject target = shareMode == ShareMode.SELF ? player.getKnownList().getObject(targetObjectId) : null;
		// All viewers finish their own cutscene, but only a personal showing can notify the NPC.
		if (shareMode != null)
			QuestEngine.getInstance().onMovieEnd(new QuestEnv(target instanceof Npc ? target : null, player, questId), movieId);
		player.getPosition().getWorldMapInstance().getInstanceHandler().onPlayMovieEnd(player, movieId);
	}
}
