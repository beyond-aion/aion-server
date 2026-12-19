package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.model.gameobjects.player.CustomPlayerState;
import com.aionemu.gameserver.network.aion.AionConnection;
import com.aionemu.gameserver.network.aion.AionServerPacket;

/**
 * Plays a cutscene. The client answers with {@link com.aionemu.gameserver.network.aion.clientpackets.CM_PLAY_MOVIE_END} once it ended, or right
 * away if it was still playing another one.
 *
 * @author -orz-, MrPoke
 */
public class SM_PLAY_MOVIE extends AionServerPacket {

	/**
	 * Who the cutscene is played for. The client only returns it in {@link com.aionemu.gameserver.network.aion.clientpackets.CM_PLAY_MOVIE_END}.
	 */
	public enum ShareMode {
		SELF(0),
		GROUP(1),
		ALLIANCE(2),
		LEAGUE(3),
		/**
		 * Like the quest's share target. Sent as it is, not as the mode it stands for.
		 */
		QUEST_SHARE(6);

		private final byte id;

		ShareMode(int id) {
			this.id = (byte) id;
		}

		public byte getId() {
			return id;
		}
	}

	private final boolean isMovie;
	private final int objectId;
	private final int questId;
	private final int cutsceneId;
	private final ShareMode shareMode;
	private final boolean canSkip;

	public SM_PLAY_MOVIE(boolean isCutsceneMovie, int objectId, int questId, int cutsceneId, boolean canSkip) {
		this(isCutsceneMovie, objectId, questId, cutsceneId, ShareMode.SELF, canSkip);
	}

	public SM_PLAY_MOVIE(boolean isCutsceneMovie, int objectId, int questId, int cutsceneId, ShareMode shareMode, boolean canSkip) {
		this.isMovie = isCutsceneMovie;
		this.objectId = objectId;
		this.questId = questId;
		this.cutsceneId = cutsceneId;
		this.shareMode = shareMode;
		this.canSkip = canSkip;
	}

	@Override
	protected void writeImpl(AionConnection con) {
		con.getActivePlayer().setCustomState(CustomPlayerState.WATCHING_CUTSCENE);
		writeC(isMovie ? 1 : 0); // if 1: CutSceneMovies else CutScenes
		writeD(objectId);
		writeD(questId);
		writeD(cutsceneId);
		writeC(shareMode.getId());
		writeC(canSkip ? 0 : 1);
	}
}
