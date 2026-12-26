package com.aionemu.gameserver.questEngine.handlers.models.xmlQuest.operations;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlType;

import com.aionemu.gameserver.network.aion.serverpackets.SM_PLAY_MOVIE.MovieType;
import com.aionemu.gameserver.network.aion.serverpackets.SM_PLAY_MOVIE.ShareMode;
import com.aionemu.gameserver.questEngine.handlers.QuestMovie;
import com.aionemu.gameserver.questEngine.model.QuestEnv;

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
	@XmlAttribute(name = "share_mode")
	protected ShareMode shareMode = ShareMode.SELF;

	@Override
	public boolean doOperate(QuestEnv env) {
		QuestMovie.play(env, id, movie ? MovieType.MOVIE : MovieType.CUTSCENE, shareMode);
		return true;
	}
}
