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
	 * Where the client takes the cutscene from: its scripted cutscenes or its prerendered movies.
	 */
	public enum MovieType {
		CUTSCENE(0),
		MOVIE(1);

		private final byte id;

		MovieType(int id) {
			this.id = (byte) id;
		}

		public static MovieType fromId(int id) {
			return id == MOVIE.id ? MOVIE : CUTSCENE;
		}
	}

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

		public static ShareMode fromId(int id) {
			for (ShareMode mode : values())
				if (mode.id == id)
					return mode;
			return null;
		}
	}

	private final MovieType movieType;
	private final int objectId;
	private final int questId;
	private final int cutsceneId;
	private final ShareMode shareMode;
	private final boolean canSkip;

	public SM_PLAY_MOVIE(MovieType movieType, int objectId, int questId, int cutsceneId, boolean canSkip) {
		this(movieType, objectId, questId, cutsceneId, ShareMode.SELF, canSkip);
	}

	public SM_PLAY_MOVIE(MovieType movieType, int objectId, int questId, int cutsceneId, ShareMode shareMode, boolean canSkip) {
		this.movieType = movieType;
		this.objectId = objectId;
		this.questId = questId;
		this.cutsceneId = cutsceneId;
		this.shareMode = shareMode;
		this.canSkip = canSkip;
	}

	/**
	 * A cutscene of no quest that the player can skip.
	 */
	public static SM_PLAY_MOVIE cutscene(int cutsceneId) {
		return new SM_PLAY_MOVIE(MovieType.CUTSCENE, 0, 0, cutsceneId, true);
	}

	/**
	 * A cutscene of no quest that the player has to watch to the end.
	 */
	public static SM_PLAY_MOVIE unskippableCutscene(int cutsceneId) {
		return new SM_PLAY_MOVIE(MovieType.CUTSCENE, 0, 0, cutsceneId, false);
	}

	@Override
	public boolean canSend(AionConnection con) {
		var player = con.getActivePlayer();
		return player != null && !player.isInCustomState(CustomPlayerState.WATCHING_CUTSCENE);
	}

	@Override
	protected void writeImpl(AionConnection con) {
		con.getActivePlayer().setCustomState(CustomPlayerState.WATCHING_CUTSCENE);
		writeC(movieType.id);
		writeD(objectId);
		writeD(questId);
		writeD(cutsceneId);
		writeC(shareMode.getId());
		writeC(canSkip ? 0 : 1);
	}
}
