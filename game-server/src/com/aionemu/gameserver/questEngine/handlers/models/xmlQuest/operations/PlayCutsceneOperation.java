package com.aionemu.gameserver.questEngine.handlers.models.xmlQuest.operations;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlType;

import com.aionemu.gameserver.network.aion.serverpackets.SM_PLAY_MOVIE.MovieType;
import com.aionemu.gameserver.network.aion.serverpackets.SM_PLAY_MOVIE;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.utils.PacketSendUtility;

/**
 * Plays a cutscene or, with {@code movie="true"}, a movie. The quest is notified by {@code on_movie_end_event} when it finished playing.
 */
@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "PlayCutsceneOperation")
public class PlayCutsceneOperation extends QuestOperation {

	@XmlAttribute(required = true)
	protected int id;
	@XmlAttribute
	protected boolean movie;

	// TODO: only plays for the player, see AbstractQuestHandler.playQuestMovie
	@Override
	public boolean doOperate(QuestEnv env) {
		int targetObjectId = env.getVisibleObject() == null ? 0 : env.getVisibleObject().getObjectId();
		MovieType movieType = movie ? MovieType.MOVIE : MovieType.CUTSCENE;
		PacketSendUtility.sendPacket(env.getPlayer(), new SM_PLAY_MOVIE(movieType, targetObjectId, env.getQuestId(), id, true));
		return true;
	}
}
