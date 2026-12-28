package com.aionemu.gameserver.network.aion;

import java.util.List;

import com.aionemu.commons.network.packet.BaseServerPacket;
import com.aionemu.gameserver.model.gameobjects.Item;
import com.aionemu.gameserver.model.items.ItemSlot;
import com.aionemu.gameserver.network.Crypt;
import com.aionemu.gameserver.network.aion.serverpackets.*;

import io.netty.buffer.ByteBuf;

/**
 * Base class for every GS -> Aion Server Packet.
 * 
 * @author -Nemesiss-
 */
public abstract class AionServerPacket extends BaseServerPacket<AionConnection> {

	static {
		register(-1, SM_CUSTOM_PACKET.class);
		register(0, SM_VERSION_CHECK.class); // S_VERSION_CHECK
		register(1, SM_STATS_INFO.class); // S_STATUS
		register(2, SM_GM_SHOW_PLAYER_STATUS.class); // S_STATUS_OTHER
		register(3, SM_STATUPDATE_HP.class); // S_HIT_POINT
		register(4, SM_STATUPDATE_MP.class); // S_MANA_POINT
		register(5, SM_ATTACK_STATUS.class); // S_HIT_POINT_OTHER
		register(6, SM_STATUPDATE_DP.class); // S_DP
		register(7, SM_DP_INFO.class); // S_DP_USER
		register(8, SM_STATUPDATE_EXP.class); // S_EXP
		// register(9, ); // S_LOGIN_CHECK
		register(10, SM_NPC_ASSEMBLER.class); // S_CUTSCENE_NPC_INFO
		register(11, SM_LEGION_UPDATE_NICKNAME.class); // S_CHANGE_GUILD_MEMBER_NICKNAME
		register(12, SM_LEGION_HISTORY.class); // S_GUILD_HISTORY
		register(13, SM_ENTER_WORLD_CHECK.class); // S_ENTER_WORLD_CHECK
		register(14, SM_NPC_INFO.class); // S_PUT_NPC
		register(15, SM_PLAYER_SPAWN.class); // S_WORLD
		// register(16, ); // S_DUMMY_PACKET
		register(17, SM_GATHERABLE_INFO.class); // S_PUT_OBJECT
		// register(18, ); // S_PUT_VEHICLE
		register(19, SM_GM_SEARCH.class); // S_BUILDER_RESULT
		register(20, SM_TELEPORT_LOC.class); // S_REQUEST_TELEPORT
		register(21, SM_BLINK.class); // S_BLINK
		register(22, SM_DELETE.class); // S_REMOVE_OBJECT
		register(23, SM_LOGIN_QUEUE.class); // S_WAIT_LIST
		register(24, SM_MESSAGE.class); // S_MESSAGE
		register(25, SM_SYSTEM_MESSAGE.class); // S_MESSAGE_CODE
		register(26, SM_INVENTORY_INFO.class); // S_LOAD_INVENTORY
		register(27, SM_INVENTORY_ADD_ITEM.class); // S_ADD_INVENTORY
		register(28, SM_DELETE_ITEM.class); // S_REMOVE_INVENTORY
		register(29, SM_INVENTORY_UPDATE_ITEM.class); // S_CHANGE_ITEM_DESC
		register(30, SM_UI_SETTINGS.class); // S_LOAD_CLIENT_SETTINGS
		register(31, SM_PLAYER_STANCE.class); // S_CHANGE_STANCE
		register(32, SM_PLAYER_INFO.class); // S_PUT_USER
		register(33, SM_CASTSPELL.class); // S_USE_SKILL
		register(34, SM_GATHER_ANIMATION.class); // S_GATHER_OTHER
		register(35, SM_GATHER_UPDATE.class); // S_GATHER
		register(36, SM_UPDATE_PLAYER_APPEARANCE.class); // S_WIELD
		register(37, SM_EMOTION.class); // S_ACTION
		register(38, SM_GAME_TIME.class); // S_TIME
		register(39, SM_TIME_CHECK.class); // S_SYNC_TIME
		register(40, SM_LOOKATOBJECT.class); // S_NPC_CHANGED_TARGET
		register(41, SM_TARGET_SELECTED.class); // S_TARGET_INFO
		register(42, SM_SKILL_CANCEL.class); // S_SKILL_CANCELED
		register(43, SM_CASTSPELL_RESULT.class); // S_SKILL_SUCCEDED
		register(44, SM_SKILL_LIST.class); // S_ADD_SKILL
		register(45, SM_SKILL_REMOVE.class); // S_DELETE_SKILL
		register(46, SM_SKILL_ACTIVATION.class); // S_TOGGLE_SKILL_ON_OFF
		// register(47, ); // S_ADD_MAINTAIN_SKILL
		// register(48, ); // S_DELETE_MAINTAIN_SKILL
		register(49, SM_ABNORMAL_STATE.class); // S_ABNORMAL_STATUS
		register(50, SM_ABNORMAL_EFFECT.class); // S_ABNORMAL_STATUS_OTHER
		register(51, SM_SKILL_COOLDOWN.class); // S_LOAD_SKILL_COOLTIME
		register(52, SM_QUESTION_WINDOW.class); // S_ASK
		register(53, SM_CLOSE_QUESTION_WINDOW.class); // S_CANCEL_ASK
		register(54, SM_ATTACK.class); // S_ATTACK
		register(55, SM_MOVE.class); // S_MOVE_NEW
		// register(56, ); // S_MOVE_OBJECT
		register(57, SM_HEADING_UPDATE.class); // S_CHANGE_DIRECTION
		register(58, SM_TRANSFORM.class); // S_POLYMORPH
		register(59, SM_GM_SHOW_PLAYER_SKILLS.class); // S_SKILL_OTHER
		register(60, SM_DIALOG_WINDOW.class); // S_NPC_HTML_MESSAGE
		register(61, SM_HOUSE_UPDATE.class); // S_PUT_BUILDINGS
		register(62, SM_SELL_ITEM.class); // S_STORE_PURCHASE_INFO
		register(63, SM_GM_SHOW_LEGION_INFO.class); // S_GUILD_OTHER_INFO
		register(64, SM_GM_BOOKMARK_ADD.class); // S_ADD_BOOKMARK
		register(65, SM_VIEW_PLAYER_DETAILS.class); // S_ITEM_LIST
		register(66, SM_GM_SHOW_LEGION_MEMBERLIST.class); // S_GUILD_OTHER_MEMBER_INFO
		register(67, SM_WEATHER.class); // S_WEATHER
		register(68, SM_PLAYER_STATE.class); // S_INVISIBLE_LEVEL
		register(69, SM_RECALLED_BY_OTHER.class); // S_RECALLED_BY_OTHER
		register(70, SM_ACTION_ANIMATION.class); // S_EFFECT
		register(71, SM_QUEST_LIST.class); // S_LOAD_WORKINGQUEST
		register(72, SM_KEY.class); // S_KEY
		register(73, SM_RESET_SKILL_COOLDOWN.class); // S_RESET_SKILL_COOLING_TIME
		register(74, SM_EXCHANGE_REQUEST.class); // S_XCHG_START
		register(75, SM_EXCHANGE_ADD_ITEM.class); // S_ADD_XCHG
		// register(76, ); // S_REMOVE_XCHG
		register(77, SM_EXCHANGE_ADD_KINAH.class); // S_XCHG_GOLD
		register(78, SM_EXCHANGE_CONFIRMATION.class); // S_XCHG_RESULT
		register(79, SM_EMOTION_LIST.class); // S_ADDREMOVE_SOCIAL
		// register(80, ); // S_CHECK_MESSAGE client answers with C_CHECK_MESSAGE (opcode 190)
		register(81, SM_TARGET_UPDATE.class); // S_USER_CHANGED_TARGET
		register(82, SM_HOUSE_EDIT.class); // S_HOUSING_OBJECT_CMD
		register(83, SM_PLASTIC_SURGERY.class); // S_EDIT_CHARACTER
		register(84, SM_CONQUEROR_PROTECTOR.class); // S_SERIAL_KILLER_LIST
		register(85, SM_INFLUENCE_RATIO.class); // S_ABYSS_NEXT_PVP_CHANGE_TIME
		register(86, SM_FORTRESS_STATUS.class); // S_ABYSS_CHANGE_NEXT_PVP_STATUS
		register(87, SM_CAPTCHA.class); // S_CAPTCHA
		register(88, SM_RENAME.class); // S_ADDED_SERVICE_CHANGE
		register(89, SM_SHOW_NPC_ON_MAP.class); // S_FIND_NPC_POS_RESULT
		register(90, SM_GROUP_INFO.class); // S_PARTY_INFO
		register(91, SM_GROUP_MEMBER_INFO.class); // S_PARTY_MEMBER_INFO
		register(92, SM_RIDE_ROBOT.class); // S_RIDE_ROBOT
		// register(93, ); // S_USE_CP_STATUS
		// register(94, ); // S_UPDATE_USE_CP_RESULT
		// register(95, ); // S_USE_CP_RESET_COST_ACK
		// register(96, ); // S_ENCHANT_EVENT_LIST
		// register(97, ); // S_GGAUTH_CHECK_QUERY
		register(98, SM_QUIT_RESPONSE.class); // S_ASK_QUIT_RESULT
		register(99, SM_CHAT_WINDOW.class); // S_ASK_INFO_RESULT 2.1
		// register(100, ); // S_FATIGUE_INFO
		register(101, SM_PET.class); // S_FUNCTIONAL_PET 2.7
		// register(102, ); // S_QUERY_NUMBER
		register(103, SM_ITEM_COOLDOWN.class); // S_LOAD_ITEM_COOLTIME 2.7
		register(104, SM_UPDATE_NOTE.class); // S_TODAY_WORDS
		register(105, SM_PLAY_MOVIE.class); // S_PLAY_CUTSCENE
		// register(106, ); // S_GET_ON_VEHICLE
		// register(107, ); // S_GET_OFF_VEHICLE
		// register(108, ); // S_HOUSING_OBJECT_LIST
		// register(109, ); // S_KICK sends error message boxes like "Authorization error" (//fsc 109 c 1) or "Unknown error" (//fsc 109 c 2). clicking ok closes the client
		register(110, SM_LEGION_INFO.class); // S_GUILD_INFO 2.7
		register(111, SM_LEGION_ADD_MEMBER.class); // S_ADD_GUILD_MEMBER
		register(112, SM_LEGION_LEAVE_MEMBER.class); // S_DELETE_GUILD_MEMBER
		register(113, SM_LEGION_UPDATE_MEMBER.class); // S_CHANGE_GUILD_MEMBER_INFO
		register(114, SM_LEGION_UPDATE_TITLE.class); // S_CHANGE_GUILD_OTHER
		register(115, SM_ATTACK_RESPONSE.class); // S_ATTACK_RESULT
		register(116, SM_HOUSE_REGISTRY.class); // S_HOUSING_CONTAINER_LIST
		// register(117, ); // S_DYNCODE_DATA
		// register(118, ); // S_SNDC_CHECK_MESSAGE
		register(119, SM_LEGION_UPDATE_SELF_INTRO.class); // S_CHANGE_GUILD_MEMBER_INTRO
		// register(120, SM_RIFT_STATUS.class); // S_WANTED_LOGIN 1.9
		register(121, SM_INSTANCE_SCORE.class); // S_INSTANT_DUNGEON_INFO
		register(122, SM_AUTO_GROUP.class); // S_MATCHMAKER_INFO
		register(123, SM_QUEST_COMPLETED_LIST.class); // S_LOAD_FINISHEDQUEST
		register(124, SM_QUEST_ACTION.class); // S_QUEST
		register(125, SM_GAMEGUARD.class); // S_NCGUARD
		// register(126, SM_BUY_LIST.class); // S_UNUSED_NEW_2 1.5.4
		register(127, SM_NEARBY_QUESTS.class); // S_UPDATE_ZONE_QUEST
		register(128, SM_PING_RESPONSE.class); // S_PING
		// register(129, ); // S_SHOP_RESULT
		register(130, SM_CUBE_UPDATE.class); // S_EVENT
		register(131, SM_HOUSE_SCRIPTS.class); // S_HOUSE_SCRIPT
		register(132, SM_FRIEND_LIST.class); // S_BUDDY_LIST
		// register(133, ); // S_BOOK_LIST
		register(134, SM_PRIVATE_STORE.class); // S_SHOP_SELL_LIST
		register(135, SM_GROUP_LOOT.class); // S_GROUP_ITEM_DIST
		register(136, SM_ABYSS_RANK_UPDATE.class); // S_ETC_STATUS
		register(137, SM_MAY_LOGIN_INTO_GAME.class); // S_SA_ACCOUNT_ITEM_NOTI
		register(138, SM_ABYSS_RANKING_PLAYERS.class); // S_ABYSS_RANKER_INFOS
		register(139, SM_ABYSS_RANKING_LEGIONS.class); // S_ABYSS_GUILD_INFOS
		register(140, SM_INSTANCE_STAGE_INFO.class); // S_WORLD_SCENE_STATUS
		register(141, SM_INSTANCE_INFO.class); // S_INSTANCE_DUNGEON_COOLTIMES
		register(142, SM_PONG.class); // S_ALIVE
		register(143, SM_DEBUG_PUT_BEACON.class); // S_DEBUG_PUT_BEACON
		register(144, SM_KISK_UPDATE.class); // S_PLACEABLE_BINDSTONE_INFO
		register(145, SM_PRIVATE_STORE_NAME.class); // S_PERSONAL_SHOP
		register(146, SM_BROKER_SERVICE.class); // S_VENDOR
		register(147, SM_INSTANCE_COUNT_INFO.class); // S_ENTER_WORLD_NOTIFY
		register(148, SM_MOTION.class); // S_CUSTOM_ANIM
		// register(149, SM_BROKER_SETTLED_LIST.class); // S_SHOPAGENT2 Systemfehler später erneut versuchen ??
		register(150, SM_UNK_3_5_1.class); // S_RESULT_PASSPORT
		register(151, SM_TRADE_IN_LIST.class); // S_TRADE_IN
		register(152, SM_SECURITY_TOKEN.class); // S_REP_WEB_SESSIONKEY
		register(153, SM_SUMMON_PANEL.class); // S_ADD_PET
		register(154, SM_SUMMON_OWNER_REMOVE.class); // S_REMOVE_PET
		register(155, SM_SUMMON_UPDATE.class); // S_CHANGE_PET_STATUS
		register(156, SM_TRANSFORM_IN_SUMMON.class); // S_CHANGE_MASTER
		register(157, SM_LEGION_MEMBERLIST.class); // S_GUILD_MEMBER_INFO
		register(158, SM_LEGION_EDIT.class); // S_CHANGE_GUILD_INFO
		// register(159, SM_TOLL_INFO.class); // S_SHOP_POINT_INFO
		// register(160, ); // S_CHANGE_NPC_STATUS
		register(161, SM_MAIL_SERVICE.class); // S_MAIL
		register(162, SM_SUMMON_USESKILL.class); // S_ALLOW_PET_USE_SKILL
		register(163, SM_WINDSTREAM.class); // S_WIND_PATH_RESULT
		register(164, SM_WINDSTREAM_ANNOUNCE.class); // S_WIND_STATE_INFO
		register(165, SM_RECIPE_COOLDOWN.class); // S_LOAD_GATHERCOMBINE_COOLTIME
		register(166, SM_FIND_GROUP.class); // S_PARTY_MATCH
		register(167, SM_REPURCHASE.class); // S_USER_SELL_HISTORY_LIST
		register(168, SM_WAREHOUSE_INFO.class); // S_LOAD_WAREHOUSE
		register(169, SM_WAREHOUSE_ADD_ITEM.class); // S_ADD_WAREHOUSE
		register(170, SM_DELETE_WAREHOUSE_ITEM.class); // S_REMOVE_WAREHOUSE
		register(171, SM_WAREHOUSE_UPDATE_ITEM.class); // S_CHANGE_WAREHOUSE_ITEM_DESC
		// register(172, SM_IN_GAME_SHOP_CATEGORY_LIST.class); // S_SHOP_CATEGORY_INFO
		// register(173, SM_IN_GAME_SHOP_LIST.class); // S_SHOP_GOODS_LIST
		// register(174, SM_IN_GAME_SHOP_ITEM.class); // S_SHOP_GOODS_INFO
		register(175, SM_ICON_INFO.class); // S_CONDITIONAL_BONUS_ATTR
		register(176, SM_TITLE_INFO.class); // S_TITLE
		register(177, SM_CHARACTER_SELECT.class); // S_2ND_PASSWORD
		register(178, SM_GROUP_DATA_EXCHANGE.class); // S_CLIENT_BROADCAST
		// register(179, SM_BROKER_REGISTERED_LIST.class); // S_FATIGUE_KOREA
		register(180, SM_CRAFT_ANIMATION.class); // S_COMBINE_OTHER
		register(181, SM_CRAFT_UPDATE.class); // S_COMBINE
		register(182, SM_ASCENSION_MORPH.class); // S_PLAY_MODE
		register(183, SM_ITEM_USAGE_ANIMATION.class); // S_USE_ITEM
		register(184, SM_CUSTOM_SETTINGS.class); // S_CHANGE_FLAG
		register(185, SM_DUEL.class); // S_DUEL
		// register(186, ); // S_CLIENTSIDE_NPC_BLINK client answers with C_CLIENTSIDE_NPC_BLINK (opcode 204). first D in CM and SM is identical (//fsc 186 d 1)
		register(187, SM_PET_EMOTE.class); // S_FUNCTIONAL_PET_MOVE
		// register(188, ); // S_RECONNECT_OTHER_SERVER destroy your ui & get kicked!
		// register(189, ); // S_LOAD_PVP_ENV
		// register(190, ); // S_CHANGE_PVP_ENV
		register(191, SM_QUESTIONNAIRE.class); // S_POLL_CONTENTS
		// register(192, ); // S_GM_COMMENT format: ddsdhs ?
		register(193, SM_DIE.class); // S_RESURRECT_INFO
		register(194, SM_RESURRECT.class); // S_RESURRECT_BY_OTHER
		register(195, SM_FORCED_MOVE.class); // S_MOVEBACK
		register(196, SM_TELEPORT_MAP.class); // S_ROUTEMAP_INFO
		register(197, SM_USE_OBJECT.class); // S_GAUGE
		register(198, SM_SHOW_NPC_MOTION.class); // S_SHOW_NPC_MOTION
		register(199, SM_L2AUTH_LOGIN_CHECK.class); // S_L2AUTH_LOGIN_CHECK
		register(200, SM_CHARACTER_LIST.class); // S_CHARACTER_LIST
		register(201, SM_CREATE_CHARACTER.class); // S_CREATE_CHARACTER
		register(202, SM_DELETE_CHARACTER.class); // S_DELETE_CHARACTER
		register(203, SM_RESTORE_CHARACTER.class); // S_RESTORE_CHARACTER
		register(204, SM_POSITION.class); // S_FORCE_BLINK
		register(205, SM_LOOT_STATUS.class); // S_LOOT
		register(206, SM_LOOT_ITEMLIST.class); // S_LOOT_ITEMLIST
		register(207, SM_RECIPE_LIST.class); // S_RECIPE_LIST
		register(208, SM_MANTRA_EFFECT.class); // S_SKILL_ACTIVATED
		register(209, SM_SIEGE_LOCATION_INFO.class); // S_ABYSS_INFO
		register(210, SM_SIEGE_LOCATION_STATE.class); // S_CHANGE_ABYSS_PVP_STATUS
		register(211, SM_PLAYER_SEARCH.class); // S_SEARCH_USER_RESULT
		// register(212, ); // S_GUILD_EMBLEM_UPLOAD_RESULT TODO: Legion Wappen format: c 0 = successful 1 = already uploaded
		register(213, SM_LEGION_SEND_EMBLEM.class); // S_GUILD_EMBLEM_IMG_BEGIN
		register(214, SM_LEGION_SEND_EMBLEM_DATA.class); // S_GUILD_EMBLEM_IMG_DATA
		register(215, SM_LEGION_UPDATE_EMBLEM.class); // S_GUILD_EMBLEM_UPDATED
		// register(216, ); // S_SKILL_PENALTY_STATUS skill related //fsc 216 cccdd 1 0 0 15000 1000 (first d: icon timer, last d: skill lock timer)
		register(217, SM_PLAYER_REGION.class); // S_SKILL_PENALTY_STATUS_OTHER
		register(218, SM_SHIELD_EFFECT.class); // S_ABYSS_SHIELD_INFO
		// register(219, ); // S_SPECTATOR_MODE format: d 5 -> switches UI to something unk and client responds with opcode 182 packet, 6 switches back to normal
		register(220, SM_ABYSS_ARTIFACT_INFO3.class); // S_ARTIFACT_INFO
		register(221, SM_HOUSE_TELEPORT.class); // S_RETURN_TO_HOUSEGATE_INFO
		register(222, SM_FRIEND_RESPONSE.class); // S_BUDDY_RESULT
		register(223, SM_BLOCK_RESPONSE.class); // S_BLOCK_RESULT
		register(224, SM_BLOCK_LIST.class); // S_BLOCK_LIST
		register(225, SM_FRIEND_NOTIFY.class); // S_NOTIFY_BUDDY
		register(226, SM_TOWNS_LIST.class); // S_TOWN_INFO_LIST
		register(227, SM_FRIEND_STATUS.class); // S_CUR_STATUS
		// register(228, SM_VIRTUAL_AUTH.class); // S_VIRTUAL_AUTH 1.5.0 - client answers with CM_MAC_ADDRESS and CM_L2AUTH_LOGIN_CHECK
		register(229, SM_CHANNEL_INFO.class); // S_CHANGE_CHANNEL
		register(230, SM_CHAT_INIT.class); // S_SIGN_CLIENT
		register(231, SM_MACRO_LIST.class); // S_LOAD_MACRO
		register(232, SM_MACRO_RESULT.class); // S_MACRO_RESULT
		register(233, SM_NICKNAME_CHECK_RESPONSE.class); // S_EXIST_RESULT
		// register(234, ); // S_EXTRA_ITEM_CHANGE_CONTEXT
		register(235, SM_BIND_POINT_INFO.class); // S_RESURRECT_LOC_INFO
		register(236, SM_RIFT_ANNOUNCE.class); // S_WORLD_INFO
		register(237, SM_ABYSS_RANK.class); // S_ABYSS_POINT
		register(238, SM_ACCOUNT_PROPERTIES.class); // S_BUILDER_LEVEL
		// register(239, ); // S_PETITION_STATUS petition/support - //fsc 239 cdhsdccd 1 0 42 TestNo. 1 127 100 5
		register(240, SM_FRIEND_UPDATE.class); // S_BUDDY_DATA
		register(241, SM_LEARN_RECIPE.class); // S_ADD_RECIPE
		register(242, SM_RECIPE_DELETE.class); // S_REMOVE_RECIPE
		register(243, SM_FORTRESS_INFO.class); // S_CHANGE_ABYSS_TELEPORTER_STATUS
		register(244, SM_FLY_TIME.class); // S_FLIGHT_POINT
		register(245, SM_ALLIANCE_INFO.class); // S_ALLIANCE_INFO
		register(246, SM_ALLIANCE_MEMBER_INFO.class); // S_ALLIANCE_MEMBER_INFO
		register(247, SM_LEAVE_GROUP_MEMBER.class); // S_GROUP_INFO
		// register(248, ); // S_GROUP_MEMBER_INFO
		register(249, SM_SHOW_BRAND.class); // S_TACTICS_SIGN
		register(250, SM_ALLIANCE_READY_CHECK.class); // S_GROUP_READY
		// register(251, ); // S_CHAR_BM_PACK_LIST first c or h must be size or type since nonzero leads to a client crash, because of incorrect following data
		register(252, SM_PRICES.class); // S_TAX_INFO
		register(253, SM_TRADELIST.class); // S_STORE_SALE_INFO
		register(254, SM_INVINCIBLE_TIME.class);
		register(255, SM_RECONNECT_KEY.class); // S_RECONNECT_KEY
		register(256, SM_HOUSE_BIDS.class); // S_AUCTION_LIST
		// register(257, ); // S_AUCTION_REGISTER TODO: Format: d "Unknown Error d"
		// register(258, ); // S_AUCTION_CANCEL
		register(259, SM_RECEIVE_BIDS.class); // S_AUCTION_BET
		// register(260, ); // S_WEB_NOTI
		// register(261, ); // S_RESULT_PASSPORT_FIRST FastTrack not available
		register(262, SM_HOUSE_PAY_RENT.class); // S_HOUSING_CHARGE_FEE
		register(263, SM_HOUSE_OWNER_INFO.class); // S_HOUSE_INFO
		register(264, SM_OBJECT_USE_UPDATE.class); // S_USE_HOUSING_OBJECT_RESULT
		// register(265, ); // S_VITAL_POINT
		register(266, SM_PACKAGE_INFO_NOTIFY.class); // S_BM_PACK_LIST
		register(267, SM_RENDER_PATH.class); // S_SERVER_VERTEX_LIST
		register(268, SM_HOUSE_OBJECT.class); // S_SEE_HOUSING_OBJECT
		register(269, SM_DELETE_HOUSE_OBJECT.class); // S_DONTSEE_HOUSING_OBJECT
		register(270, SM_HOUSE_OBJECTS.class); // S_HOUSING_MY_OBJECT_LIST
		register(271, SM_HOUSE_RENDER.class); // S_SEE_HOUSE
		register(272, SM_DELETE_HOUSE.class); // S_DONTSEE_HOUSE
		// register(273, ); // S_HOUSING_REFRESH_TOKEN_RES
		register(274, SM_GF_WEBSHOP_TOKEN_RESPONSE.class); // S_GF_WEBSHOP_TOKEN_RES
		register(275, SM_HOUSE_ACQUIRE.class); // S_CHANGE_GUILD_MEMBER_HOUSE
		register(276, SM_STATS_STATUS_UNK.class); // S_SERVER_AVAILABLE_NOTIFY
		// register(277, ); // S_LITE_CLIENT_ERROR download parts, "client is restricted, you have to download part 1 first"
		// register(278, ); // S_NPC_EXT_INFO shows remaining usage time in the NPC's tooltip
		register(279, SM_MARK_FRIENDLIST.class); // S_OFFLINE_BUDDY_LIST
		register(280, SM_CHALLENGE_LIST.class); // S_CHALLENGE_TASK
		// register(281, ); // S_MGSERVER_CONNECT_INFO
		// register(282, ); // S_USER_EXPERIENCE_LV shows buff icon + symbols next to players name //fsc 282 dd playerObjId iconId (2 = Reward for new user, 3 = reward for returning user, 10 benefits for special user)
		// register(283, SM_DISPUTE_LAND.class); // S_SPVP_STATUS
		register(284, SM_SHOW_DECOMPOSABLE.class); // S_DISASSEMBLY_ITEMLIST
		register(285, SM_MEGAPHONE.class); // S_MEGAPHONE
		register(286, SM_SELECT_DECOMPOSABLE_RESULT.class); // S_SELECT_DISASSEMBLY_ITEM_RESULT
		// register(287, ); // S_RUN_EVENT_MC_MACRO
		register(288, SM_TUNE_RESULT.class); // S_REIDENTIFY_PREVIEW
		register(289, SM_UNWRAP_ITEM.class); // S_UNPACK_ITEM
		register(290, SM_QUEST_REPEAT.class); // S_RESET_REPEAT_QUEST
		// register(291, SM_UNK_4_5.class); // S_REPLY_NP_LOGIN_GAMESVR
		register(292, SM_LAUNCHER_ARGS.class); // S_LAUNCHER_ARGS
		register(293, SM_AFTER_SIEGE_LOCINFO_475.class); // S_ABYSS_INFO_GAB1_SPEC
		// register(294, ); // S_REPLY_NP_CONSUME_TOKEN_RESULT
		// register(295, ); // S_REPLY_NP_AUTH_TOKEN
		register(296, SM_HOTSPOT.class); // S_HOTSPOT
		// register(297, ); // S_CHAT_ACCUSE
		register(298, SM_UPGRADE_ARCADE.class); // S_GOTCHA_NOTIFY
		register(299, SM_ATREIAN_PASSPORT.class); // S_LOGIN_EVENT_LIST
		// register(300, ); // S_PROC_BREAK_NOTI
		// register(301, ); // S_REP_REGISTER_MONEY_TRADE
		register(302, SM_LEGION_DOMINION_RANK.class); // S_LEGION_DOMINION_RANKING
		register(303, SM_LEGION_DOMINION_LOC_INFO.class); // S_LEGION_DOMINION_OWNERSHIP_INFO
		// register(304, ); // S_LEGION_DOMINION_DUNGEON_USER_STATUS_LIST
	}

	public static final int MAX_CLIENT_SUPPORTED_PACKET_SIZE = 8192;
	public static final int MAX_BODY_SIZE = MAX_CLIENT_SUPPORTED_PACKET_SIZE - 7; // 8192 - 2 (body length) - 2 (opcode) - 1 (staticServerPacketCode) - 2 (opcode flipped bits)

	public static int byteLengthForString(String text) {
		if (text == null || text.isEmpty())
			return 2;
		return (text.length() + 1) * 2;
	}

	public static int byteLengthForFixedString(int fixedLength) {
		return (fixedLength + 1) * 2;
	}

	@Override
	protected void writeOpcode() {
		// obfuscate packet id
		int op = Crypt.encodeServerPacketOpcode(getOpcode());
		buf.writeShortLE(op);
		// put static server packet code
		buf.writeByte(Crypt.staticServerPacketCode);
		// for checksum?
		buf.writeShortLE(~op);
	}

	public final ByteBuf getBuf() {
		return this.buf;
	}

	protected final void writeS(String text, int fixedLength) {
		writeFixedString(buf, text, fixedLength);
	}

	/**
	 * Write string to buffer with a fixed length. Characters exceeding fixedLength will be truncated. Missing ones will be zero-padded.
	 * The number of written bytes to the buffer is fixedLength * 2 + 2. The additional two bytes are the terminating (zero) char which the client
	 * always requires. One could actually populate that last char normally and it would be displayed on client side, but then following data may get
	 * corrupted.
	 */
	public static void writeFixedString(ByteBuf buf, String text, int fixedLength) {
		if (text == null || text.isEmpty()) {
			buf.writeZero(byteLengthForFixedString(fixedLength));
		} else {
			for (int i = 0; i < fixedLength; i++)
				buf.writeShortLE(i < text.length() ? text.charAt(i) : 0);
			buf.writeShortLE(0);
		}
	}

	@SuppressWarnings("lossy-conversions")
	protected final void writeEquippedItems(List<Item> items) {
		int mask = 0;
		for (Item item : items) {
			mask |= item.getEquipmentSlot();
			// remove sub hand mask bits (sub hand is present on TwoHandeds by default and would produce display bugs)
			if (ItemSlot.isTwoHandedWeapon(item.getEquipmentSlot()))
				mask &= ~ItemSlot.SUB_HAND.getSlotIdMask();
		}

		writeD(mask);
		for (Item item : items) {
			writeD(item.getItemSkinTemplate().getTemplateId());
			writeD(item.getGodStoneId());
			writeDyeInfo(item.getItemColor());
			writeH(item.getItemEnchantParam());
			writeH(0); // 4.7
		}
	}

	/**
	 * Writes dye information (dye status + 3 byte RGB value) to the buffer.
	 * 
	 * @param rgb
	 *          - may be null
	 */
	protected final void writeDyeInfo(Integer rgb) {
		if (rgb == null) {
			writeB(new byte[4]);
		} else {
			writeC(1); // dye status (1 = dyed, 0 = not dyed)
			writeC((rgb & 0xFF0000) >> 16); // r
			writeC((rgb & 0xFF00) >> 8); // g
			writeC(rgb & 0xFF); // b
		}
	}
}
