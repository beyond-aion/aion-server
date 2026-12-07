package com.aionemu.gameserver.network.aion;

import com.aionemu.commons.network.packet.ClientPacketFactory;
import com.aionemu.gameserver.network.Crypt;
import com.aionemu.gameserver.network.aion.AionConnection.State;
import com.aionemu.gameserver.network.aion.clientpackets.*;

import io.netty.buffer.ByteBuf;

/**
 * @author Neon
 */
public class AionClientPacketFactory extends ClientPacketFactory<AionConnection, AionClientPacket> {

	private static final AionClientPacketFactory INSTANCE = new AionClientPacketFactory();

	private AionClientPacketFactory() {
		super(5);
		register(0, CM_VERSION_CHECK.class, State.CONNECTED); // C_VERSION (VersionPacket)
		// register(1, ); // C_QUERY_PASSPORT (QueryPassportPacket)
		register(2, CM_DISCONNECT.class, State.AUTHED, State.IN_GAME); // C_LOGOUT (LogoutPacket)
		register(3, CM_QUIT.class, State.AUTHED, State.IN_GAME); // C_ASK_QUIT (AskQuitPacket)
		register(4, CM_MAY_QUIT.class, State.IN_GAME); // C_READY_TO_QUIT (ReadyToQuitPacket)
		register(5, CM_REVIVE.class, State.IN_GAME); // C_DEAD_RESTART (DeadRestartPacket)
		// register(6, ); // C_CHECK_LEVEL_DATA_VERSION (CheckLevelDataVersionPacket) sent when executing "\g_send_level_version 1" from the in-game console
		register(7, CM_CHARACTER_EDIT.class, State.AUTHED); // C_EDIT_CHARACTER (EditCharacterPacket)
		register(8, CM_ENTER_WORLD.class, State.AUTHED); // C_ENTER_WORLD (EnterWorldPacket)
		register(9, CM_LEVEL_READY.class, State.IN_GAME); // C_LEVEL_READY (LevelReadyPacket)
		register(10, CM_UI_SETTINGS.class, State.IN_GAME); // C_SAVE_CLIENT_SETTINGS (SaveClientSettingsPacket)
		register(11, CM_OBJECT_SEARCH.class, State.IN_GAME); // C_FIND_NPC_POS (FindNpcPosPacket)
		register(12, CM_CUSTOM_SETTINGS.class, State.IN_GAME); // C_CHANGE_OPTION_FLAGS (ChangeOptionFlagsPacket)
		// register(13, ); // C_CHANGE_DIRECTION (ChangeDirectionPacket)
		register(14, CM_CAPTCHA.class, State.IN_GAME); // C_CAPTCHA (ReceiveCaptchaAnswerPacket)
		register(15, CM_TELEPORT_ANIMATION_DONE.class, State.IN_GAME); // C_ACCEPT_TELEPORT (AcceptTeleportPacket)
		register(16, CM_LEGION_SEND_EMBLEM_INFO.class, State.IN_GAME); // C_REQUEST_GUILD_NAME (RequestGuildName)
		register(17, CM_BLINK.class, State.IN_GAME); // C_BLINK (ReturnBlinkPacket)
		register(18, CM_TIME_CHECK.class, State.CONNECTED, State.AUTHED, State.IN_GAME); // C_SYNC_TIME (SyncTimePacket)
		register(19, CM_GATHER.class, State.IN_GAME); // C_GATHER (GatherPacket)
		// register(20, ); // C_MINIGAME (MinigamePacket) likely tied to -minigame client start parameter
		register(21, CM_PET_EMOTE.class, State.IN_GAME); // C_FUNCTIONAL_PET_MOVE (FunctionalPetActionMoveOrActionPacket)
		register(22, CM_PET.class, State.IN_GAME); // C_FUNCTIONAL_PET (FunctionalPetPacket)
		register(23, CM_OPEN_STATICDOOR.class, State.IN_GAME); // C_TOGGLE_DOOR (ToggleDoorPacket)
		// register(24, ); // C_TOGGLE_CHEST (ToggleChestPacket)
		// register(25, ); // C_GIVE_ITEM (GiveItemPacket)
		// register(26, ); // C_PETITION (PetitionPacket)
		register(27, CM_CHAT_MESSAGE_PUBLIC.class, State.IN_GAME); // C_SAY (SayPacket)
		register(28, CM_CHAT_MESSAGE_WHISPER.class, State.IN_GAME); // C_WHISPER (WhisperPacket)
		register(29, CM_LEGION_DOMINION_REQUEST_RANKING.class, State.IN_GAME); // C_REQUEST_LEGION_DOMINION_RANKIN
		register(30, CM_HOUSE_SCRIPT.class, State.IN_GAME); // C_SAVE_HOUSE_SCRIPT (SaveHouseScriptPacket)
		register(31, CM_TARGET_SELECT.class, State.IN_GAME); // C_CHANGE_TARGET (ChangeTargetPacket)
		register(32, CM_ATTACK.class, State.IN_GAME); // C_ATTACK (AttackPacket)
		register(33, CM_CASTSPELL.class, State.IN_GAME); // C_USE_SKILL (UseSkillPacket)
		register(34, CM_TOGGLE_SKILL_DEACTIVATE.class, State.IN_GAME); // C_TURN_OFF_TOGGLE_SKILL (FUN_14060eed0)
		register(35, CM_REMOVE_ALTERED_STATE.class, State.IN_GAME); // C_TURN_OFF_ABNORMAL_STATUS (TurnOffAbnormalStatusPacket)
		// register(36, ); // C_TURN_OFF_MAINTAIN_SKILL (&LAB_14060f880)
		register(37, CM_USE_ITEM.class, State.IN_GAME); // C_USE_ITEM (&LAB_14060fc40)
		register(38, CM_EQUIP_ITEM.class, State.IN_GAME); // C_USE_EQUIPMENT_ITEM (&LAB_140610070)
		register(39, CM_CHAT_PLAYER_INFO.class, State.IN_GAME); // C_ASK_PC_INFO (AskPCInfoPacket)
		register(40, CM_PLAYER_LISTENER.class, State.IN_GAME); // C_SAVE (SavePacket)
		register(41, CM_BUILDER_COMMAND.class, State.IN_GAME); // C_BUILDER_COMMAND (BuilderCommandPacket)
		register(42, CM_BUILDER_CONTROL.class, State.IN_GAME); // C_BUILDER_CONTROL (&LAB_140610e40)
		register(43, CM_EMOTION.class, State.IN_GAME); // C_ACTION (ActionPacket)
		register(44, CM_PING.class, State.IN_GAME, State.AUTHED); // C_ALIVE (AlivePacket)
		register(45, CM_LEGION.class, State.IN_GAME); // C_GUILD (GuildPacket)
		register(46, CM_INSTANCE_LEAVE.class, State.IN_GAME); // C_LEAVE_INSTANTDUNGEON (LeaveInstantDungeonPacket)
		register(47, CM_LEGION_SEND_EMBLEM.class, State.IN_GAME); // C_REQUEST_GUILD_EMBLEM_IMG (RequestGuildEmblemPacket)
		register(48, CM_MOVE.class, State.IN_GAME); // C_MOVE_NEW (MoveNewPacket)
		register(49, CM_MOVE_IN_AIR.class, State.IN_GAME); // C_PATH_FLY (PathFlyPacket)
		register(50, CM_QUESTION_RESPONSE.class, State.IN_GAME); // C_ANSWER (AnswerPacket)
		register(51, CM_BUY_ITEM.class, State.IN_GAME); // C_BUY_SELL (&LAB_140615590)
		register(52, CM_SHOW_DIALOG.class, State.IN_GAME); // C_START_DIALOG (StartDialogPacket)
		register(53, CM_CLOSE_DIALOG.class, State.IN_GAME); // C_END_DIALOG (EndDialogPacket)
		register(54, CM_DIALOG_SELECT.class, State.IN_GAME); // C_HACTION (HActionPacket)
		register(55, CM_LEGION_HISTORY.class, State.IN_GAME); // C_REQUEST_GUILD_HISTORY (RequestGuildHistoryPacket)
		// register(56, ); // C_BOOKMARK (BookmarkPacket)
		// register(57, ); // C_DELETE_BOOKMARK (DeleteBookmarkPacket)
		register(58, CM_SET_NOTE.class, State.IN_GAME); // C_TODAY_WORDS (TodayWordsPacket)
		register(59, CM_LEGION_MODIFY_EMBLEM.class, State.IN_GAME); // C_CHANGE_EMBLEM_VER (ChangeEmblemVerPacket)
		// register(60, ); // C_REQUEST_ABYSS_OP_POINTS
		register(61, CM_CHAT_GROUP_INFO.class, State.IN_GAME); // C_ASK_PARTY_INFO (AskPartyInfoPacket)
		register(62, CM_CHECK_PAK.class, State.IN_GAME); // C_ASK_LOG (AskLogPacket)
		register(63, CM_EXCHANGE_REQUEST.class, State.IN_GAME); // C_ASK_XCHG (AskExchangePacket)
		register(64, CM_EXCHANGE_ADD_ITEM.class, State.IN_GAME); // C_ADD_XCHG (AddExchangePacket)
		// register(65, ); // C_REMOVE_XCHG (RemoveExchangePacket)
		register(66, CM_EXCHANGE_ADD_KINAH.class, State.IN_GAME); // C_XCHG_GOLD (ExchangeGoldPacket)
		register(67, CM_EXCHANGE_LOCK.class, State.IN_GAME); // C_CHECK_XCHG (CheckExchangePacket)
		register(68, CM_EXCHANGE_OK.class, State.IN_GAME); // C_ACCEPT_XCHG (&LAB_140618cd0)
		register(69, CM_EXCHANGE_CANCEL.class, State.IN_GAME); // C_CANCEL_XCHG (CancelExchangePacket)
		register(70, CM_WINDSTREAM.class, State.IN_GAME); // C_WIND_PATH (WindPathPacket)
		register(71, CM_MOTION.class, State.IN_GAME); // C_CUSTOM_ANIM (CustomAnimPacket)
		register(72, CM_HOUSE_KICK.class, State.IN_GAME); // C_HOUSING_KICK (HousingKickPacket)
		register(73, CM_HOUSE_SETTINGS.class, State.IN_GAME); // C_HOUSING_CONFIG (HousingConfigPacket)
		register(74, CM_MANASTONE.class, State.IN_GAME); // C_ENCHANT_ITEM (EnchantItemPacket)
		register(75, CM_HOUSE_DECORATE.class, State.IN_GAME); // C_HOUSING_CUSTOMIZE (HousingCustomizePacket)
		register(76, CM_LEGION_WH_KINAH.class, State.IN_GAME); // C_GUILD_FUND (GuildFundPacket)
		register(77, CM_FIND_GROUP.class, State.IN_GAME); // C_PARTY_MATCH (PartyMatchPacket)
		register(78, CM_CHARGE_ITEM.class, State.IN_GAME); // C_CHARGE_ITEM (&LAB_14061f4c0)
		register(79, CM_GROUP_DATA_EXCHANGE.class, State.IN_GAME); // C_CLIENT_BROADCAST (ClientBroadcastPacket)
		register(80, CM_DELETE_QUEST.class, State.IN_GAME); // C_GIVE_UP_QUEST (GiveUpQuestPacket)
		register(81, CM_PLAY_MOVIE_END.class, State.IN_GAME); // C_QUIT_CUTSCENE (QuitCutScenePacket)
		register(82, CM_HOUSE_EDIT.class, State.IN_GAME); // C_HOUSING_OBJECT (HousingObjectPacket)
		// register(83, ); // C_HOUSING_OBJECT_LIST (HousingObjectListPacket)
		register(84, CM_STOP_TRAINING.class, State.IN_GAME); // C_ACCOUNT_INSTANTDUNGEON (AccountInstantDungeon)
		// register(85, ); // C_UNUSED_NEW_5
		// register(86, ); // C_QUERY_NUMBER_RESULT (QueryNumberResultPacket)
		// register(87, ); // C_FATIGUE_KOREA (&LAB_140621240)
		register(88, CM_BUY_TRADE_IN_TRADE.class, State.IN_GAME); // C_TRADE_IN (&LAB_140621590)
		register(89, CM_RECIPE_DELETE.class, State.IN_GAME); // C_RECIPE_DELETE (RecipeDeletePacket)
		register(90, CM_ITEM_REMODEL.class, State.IN_GAME); // C_CHANGE_ITEM_SKIN (ChangeItemSkinPacket)
		// register(91, ); // C_GIVE_ITEM_PROC (GiveItemProcPacket) godstone socketing happens via CM_MANASTONE now (no npc required anymore since version 4.7)
		register(92, CM_SECURITY_TOKEN.class, State.CONNECTED, State.AUTHED, State.IN_GAME); // C_REQ_WEB_SESSIONKEY (RequestWebSessionKey)
		// register(93, ); // C_GET_ON_VEHICLE (GetOnVehiclePacket)
		// register(94, ); // C_GET_OFF_VEHICLE (GetOffVehiclePacket)
		register(95, CM_HOUSE_TELEPORT_BACK.class, State.IN_GAME); // C_RETURN_TO_HOUSEGATE (ReturnToHouseGatePacket)
		register(96, CM_PLAYER_STATUS_INFO.class, State.IN_GAME); // C_PARTY (PartyPacket)
		register(97, CM_INVITE_TO_GROUP.class, State.IN_GAME); // C_PARTY_BY_NAME (&LAB_1406224a0)
		// register(98, ); // C_ALLI_CHANGE_GROUP (AllianceChangeGroupPacket)
		// register(99, ); // C_UNUSED_19
		register(100, CM_VIEW_PLAYER_DETAILS.class, State.IN_GAME); // C_VIEW_OTHER_INVENTORY (ViewOtherInventoryPacket)
		// register(101, ); // C_USE_CP_RESET_COST_REQ
		// register(102, ); // C_UPDATE_USE_CP
		register(103, CM_PING_REQUEST.class, State.IN_GAME); // C_PING (&LAB_140632c80)
		register(104, CM_GAMEGUARD.class, State.IN_GAME, State.AUTHED); // C_NCGUARD (FUN_140632e50)
		// register(105, ); // C_UNUSED_21
		// register(106, ); // C_PLATE (PlatePacket)
		register(107, CM_CLIENT_COMMAND_ROLL.class, State.IN_GAME); // C_SIMPLE_DICE (SimpleDicePacket)
		register(108, CM_GROUP_DISTRIBUTION.class, State.IN_GAME); // C_SPLIT_GOLD (SplitGoldPacket)
		// register(109, CM_SHOW_LOCATION.class, State.IN_GAME); // C_GET_PK_COUNT (CheckPkPacket) when writing /loc or /location in chat (response is SM_SYSTEM_MESSAGE.STR_CMD_LOCATION_DESC)
		register(110, CM_MARK_FRIENDLIST.class, State.IN_GAME); // C_QUERY_BUDDY (QueryBuddyPacket)
		register(111, CM_FRIEND_ADD.class, State.IN_GAME); // C_ADD_BUDDY (AddBuddyPacket)
		register(112, CM_FRIEND_DEL.class, State.IN_GAME); // C_REMOVE_BUDDY (RemoveBuddyPacket)
		// register(113, ); // C_SMS (SMSPacket)
		register(114, CM_DUEL_REQUEST.class, State.IN_GAME); // C_DUEL (DuelPacket)
		// register(115, ); // C_UNUSED__03
		register(116, CM_DELETE_ITEM.class, State.IN_GAME); // C_DESTROY_ITEM (DestroyItemPacket)
		register(117, CM_BROKER_SELL_WINDOW.class, State.IN_GAME); // C_VENDOR_AVG_SOLDPRICE
		register(118, CM_ABYSS_RANKING_LEGIONS.class, State.IN_GAME); // C_REQUEST_ABYSS_GUILD_INFO (RequestAbyssGuildInfoPacket)
		register(119, CM_PRIVATE_STORE.class, State.IN_GAME); // C_PERSONAL_SHOP (PersonalShopPacket)
		register(120, CM_PRIVATE_STORE_NAME.class, State.IN_GAME); // C_SHOP_MSG (ShopMsgPacket)
		register(121, CM_SUMMON_COMMAND.class, State.IN_GAME); // C_PET_ORDER (PetOrderPacket)
		// register(122, ); // C_GIVE_EXP_TO_PET (GiveExpToPetPacket)
		register(123, CM_BROKER_LIST.class, State.IN_GAME); // C_VENDOR_ITEMLIST_CATEGORY (VendorItemListCategoryPacket)
		register(124, CM_BROKER_SEARCH.class, State.IN_GAME); // C_VENDOR_ITEMLIST_NAME (VendorItemListNamePacket)
		register(125, CM_BROKER_REGISTERED.class, State.IN_GAME); // C_VENDOR_MYLIST (VendorMyListPacket)
		register(126, CM_BUY_BROKER_ITEM.class, State.IN_GAME); // C_VENDOR_BUY (VendorBuyPacket)
		register(127, CM_REGISTER_BROKER_ITEM.class, State.IN_GAME); // C_VENDOR_COMMIT (&LAB_1406272c0)
		register(128, CM_BROKER_CANCEL_REGISTERED.class, State.IN_GAME); // C_VENDOR_CANCEL (VendorCancelPacket)
		register(129, CM_BROKER_SETTLE_LIST.class, State.IN_GAME); // C_VENDOR_MYLOG (VendorMyLogPacket)
		register(130, CM_BROKER_SETTLE_ACCOUNT.class, State.IN_GAME); // C_VENDOR_COLLECT (VendorCollectPacket)
		// register(131, ); // C_COMMPACKET (CommPacket)
		register(132, CM_SEND_MAIL.class, State.IN_GAME); // C_MAIL_WRITE (MailWritePacket)
		register(133, CM_CHECK_MAIL_LIST.class, State.IN_GAME); // C_MAIL_LIST (MailListPacket)
		register(134, CM_READ_MAIL.class, State.IN_GAME); // C_MAIL_READ (MailReadPacket)
		// register(135, ); // C_MAIL_SETREAD (MailSetReadPacket)
		register(136, CM_GET_MAIL_ATTACHMENT.class, State.IN_GAME); // C_MAIL_GETITEM (MailGetItemPacket)
		register(137, CM_DELETE_MAIL.class, State.IN_GAME); // C_MAIL_DELETE (MailDeletePacket)
		// register(138, ); // C_DICE (DicePacket)
		register(139, CM_TITLE_SET.class, State.IN_GAME); // C_CHANGE_TITLE (ChangeTitlePacket)
		// register(140, ); // C_REMOVE_TITLE (&LAB_14062bca0)
		register(141, CM_CRAFT.class, State.IN_GAME); // C_COMBINE (&LAB_14062c030)
		// register(142, ); // C_LOCATION (LocationPacket)
		// register(143, ); // C_MOVEBACK (MoveBackPacket)
		// register(144, ); // C_RECONNECT (ReconnectPacket)
		register(145, CM_QUESTIONNAIRE.class, State.IN_GAME); // C_POLL_ANSWER (PollAnswer)
		register(146, CM_REJECT_REVIVE.class, State.IN_GAME); // C_REJECT_RESURRECT_BY_OTHER (RejectResurrectByOther)
		register(147, CM_HEADING_UPDATE.class, State.IN_GAME); // C_SPIN (SpinPacket)
		register(148, CM_TELEPORT_SELECT.class, State.IN_GAME); // C_DESTINATION_AIRPORT (DestinationAirport)
		register(149, CM_L2AUTH_LOGIN_CHECK.class, State.CONNECTED); // C_L2AUTH_LOGIN (L2AuthLoginPacket)
		register(150, CM_CHARACTER_LIST.class, State.AUTHED); // C_CHARACTER_LIST (&LAB_14062dce0)
		register(151, CM_CREATE_CHARACTER.class, State.AUTHED); // C_CREATE_CHARACTER (CreateCharacterPacket)
		register(152, CM_DELETE_CHARACTER.class, State.AUTHED); // C_DELETE_CHARACTER (DeleteCharacterPacket)
		register(153, CM_RESTORE_CHARACTER.class, State.AUTHED); // C_RESTORE_CHARACTER (RestoreCharacterPacket)
		register(154, CM_START_LOOT.class, State.IN_GAME); // C_LOOT (LootPacket)
		register(155, CM_LOOT_ITEM.class, State.IN_GAME); // C_LOOT_ITEM (&LAB_140630080)
		register(156, CM_MOVE_ITEM.class, State.IN_GAME); // C_MOVE_ITEM_TO_ANOTHER_SLOT (&LAB_140630410)
		register(157, CM_SPLIT_ITEM.class, State.IN_GAME); // C_MOVE_STACKABLE_ITEM (MoveStackableItemPacket)
		register(158, CM_RECIPE_LIST.class, State.IN_GAME); // C_RECIPE_LIST (RecipeListPacket)
		register(159, CM_PLAYER_SEARCH.class, State.IN_GAME); // C_SEARCH_USERS (SearchUserPacket)
		register(160, CM_LEGION_UPLOAD_INFO.class, State.IN_GAME); // C_UPLOAD_GUILD_EMBLEM_IMG_BEGIN (UploadGuildEmblemImgBegin)
		register(161, CM_LEGION_UPLOAD_EMBLEM.class, State.IN_GAME); // C_UPLOAD_GUILD_EMBLEM_IMG_DATA (&LAB_1406317e0)
		register(162, CM_READ_EXPRESS_MAIL.class, State.IN_GAME); // C_MAIL_POSTMAN (&LAB_14062af30)
		register(163, CM_ALL_FOG_CLEARED.class, State.IN_GAME); // C_ALL_FOG_CLEARED (AllFogClearedPacket)
		register(164, CM_QUEST_SHARE.class, State.IN_GAME); // C_SHARE_QUEST (ShareQuestPacket)
		// register(165, ); // C_ADD_BUDDY_ANS (&LAB_140633c60)
		register(166, CM_BLOCK_ADD.class, State.IN_GAME); // C_ADD_BLOCK (AddBlockPacket)
		register(167, CM_BLOCK_DEL.class, State.IN_GAME); // C_REMOVE_BLOCK (RemoveBlockPacket)
		// register(168, ); // C_QUERY_BLOCK (QueryBlockPacket)
		// register(169, ); // C_CHANGE_BLOCK_NAME (ChangeBlockNamePacket)
		register(170, CM_FRIEND_STATUS.class, State.IN_GAME); // C_CUR_STATUS (CurrentStatusPacket)
		// register(171, CM_VIRTUAL_AUTH.class, State.AUTHED, State.IN_GAME); // C_VIRTUAL_AUTH (VirtualAuthPacket)
		register(172, CM_CHANGE_CHANNEL.class, State.IN_GAME); // C_CHANGE_CHANNEL (ChangeChannelPacket)
		// register(173, ); // C_FOLLOW_CHANNEL (FollowChannelPacket)
		register(174, CM_CHAT_AUTH.class, State.IN_GAME); // C_SIGN_CLIENT (SignClientPacket)
		register(175, CM_MACRO_CREATE.class, State.IN_GAME); // C_SAVE_MACRO (SaveMacroPacket)
		register(176, CM_MACRO_DELETE.class, State.IN_GAME); // C_DELETE_MACRO (DeleteMacroPacket)
		register(177, CM_CHECK_NICKNAME.class, State.AUTHED); // C_CHECK_EXIST (CheckExistPacket)
		register(178, CM_REPLACE_ITEM.class, State.IN_GAME); // C_SWAP_ITEM_SLOT (SwapItemSlotPacket)
		register(179, CM_BLOCK_SET_REASON.class, State.IN_GAME); // C_CHANGE_BLOCK_MEMO (&LAB_140636e00)
		register(180, CM_DEBUG_COMMAND.class, State.IN_GAME); // C_DEBUG_COMMAND (DebugCommandPacket)
		register(181, CM_SHOW_BRAND.class, State.IN_GAME); // C_TACTICS_SIGN (&LAB_1406375b0)
		// register(182, CM_GM_COMMAND_ACTION.class, State.IN_GAME); // C_SPECTATOR_MODE (SpectatorModePacket)
		register(183, CM_RECONNECT_AUTH.class, State.AUTHED); // C_RECONNECT_AUTH (&LAB_1406384c0)
		register(184, CM_GROUP_LOOT.class, State.IN_GAME); // C_GROUP_ITEM_DIST (&LAB_140638740)
		register(185, CM_DISTRIBUTION_SETTINGS.class, State.IN_GAME); // C_GROUP_CHANGE_LOOTDIST (GroupChangeLootDistPacket)
		register(186, CM_MAY_LOGIN_INTO_GAME.class, State.AUTHED); // C_SA_ACCOUNT_ITEM_QUERY (SAAccountItemQueryPacket)
		// register(187, ); // C_SA_ACCOUNT_ITEM_ACK (SAAccountItemAckPacket)
		register(188, CM_ABYSS_RANKING_PLAYERS.class, State.IN_GAME); // C_REQUEST_ABYSS_RANKER_INFO (RequestAbyssRankerInfoPacket)
		register(189, CM_MAC_ADDRESS.class, State.CONNECTED); // C_ROUTE_INFO (RouteInfoPacket)
		// register(190, ); // C_CHECK_MESSAGE (&LAB_140639ed0) sent when receiving S_CHECK_MESSAGE (opcode 80), contains 16 (static) bytes which change every 5s, maybe some kind of consistency check
		register(191, CM_REPORT_PLAYER.class, State.IN_GAME); // C_ACCUSE_CHARACTER (AccuseCharacterPacket)
		register(192, CM_INSTANCE_INFO.class, State.IN_GAME); // C_INSTANCE_DUNGEON_COOLTIMES (InstanceDungeonCooltimePacket)
		// register(193, ); // C_SHOP_REQUEST
		register(194, CM_SHOW_RESTRICTIONS.class, State.IN_GAME); // C_ASK_BOT_POINT (&LAB_14063b3e0) when writing /restriction in chat
		register(195, CM_RECALLED_BY_OTHER_ANSWER.class, State.IN_GAME); // C_RECALLED_BY_OTHER_ANSWER (&LAB_14063b5b0) when player accepts/declines SM_RECALLED_BY_OTHER window
		register(196, CM_SHOW_MAP.class, State.IN_GAME); // C_REQUEST_SERIAL_KILLER_LIST (RequestSerialKillerListPacket)
		register(197, CM_APPEARANCE.class, State.IN_GAME); // C_ADDED_SERVICE_REQUEST (&LAB_14063ba60)
		// register(198, ); // C_SNDC_CHECK_MESSAGE (SndcCheckMessagePacket)
		// register(199, ); // C_GGAUTH_CHECK_ANSWER (GGAuthCheckAnswerPacket)
		register(200, CM_AUTO_GROUP.class, State.IN_GAME); // C_MATCHMAKER_REQ (MatchMakerReqPacket)
		register(201, CM_SUMMON_MOVE.class, State.IN_GAME); // C_CLIENTSIDE_NPC_MOVE (NpcMovePacket)
		register(202, CM_SUMMON_EMOTION.class, State.IN_GAME); // C_CLIENTSIDE_NPC_ACTION (NpcActionPacket)
		register(203, CM_SUMMON_ATTACK.class, State.IN_GAME); // C_CLIENTSIDE_NPC_ATTACK (NpcAttackPacket)
		// register(204, ); // C_CLIENTSIDE_NPC_BLINK (NpcReturnBlinkPacket) sent when receiving S_CLIENTSIDE_NPC_BLINK (opcode 186)
		register(205, CM_SUMMON_CASTSPELL.class, State.IN_GAME); // C_CLIENTSIDE_NPC_USE_SKILL (NpcUseSkillPacket)
		register(206, CM_FUSION_WEAPONS.class, State.IN_GAME); // C_COMPOUND_2H_WEAPON (&LAB_14063f670)
		register(207, CM_BREAK_WEAPONS.class, State.IN_GAME); // C_REMOVE_COMPOUND (RemoveCompoundOfTwoHandWeaponPacket)
		register(208, CM_COMPOSITE_STONES.class, State.IN_GAME); // C_COMPOUND_ENCHANT_ITEM (FUN_1406457b0)
		// register(209, ); // C_ASK_GLOBAL_PLAYTIME_FATIGUE_INFO (AskGlobalPlaytimeFatigueInfoPacket)
		register(210, CM_CHARACTER_PASSKEY.class, State.AUTHED); // C_2ND_PASSWORD (SecondPasswordPacket)
		// register(211, ); // C_UNUSED_2ND_PASSWORD1
		// register(212, ); // C_UNUSED_2ND_PASSWORD2
		register(213, CM_CHECK_MAIL_UNK.class, State.IN_GAME); // C_SA_GOODSLIST (ShopAgent2GoodsList) TODO
		// register(214, ); // C_SA_CONFIRMGOODS (ShopAgent2ConfirmGoods)
		// register(215, CM_DIRECT_ENTER_WORLD.class, State.IN_GAME); // C_REQUEST_DIRECT_ENTER_WORLD (RequestDirectEnterWorldPacket)
		// register(216, CM_REQUEST_BEGINNER_SERVER.class, State.IN_GAME); // C_REQUEST_BEGINNER_SERVER (RequestBeginnerServerPacket)
		// register(217, CM_REQUEST_RETURN_SERVER.class, State.IN_GAME); // C_REQUEST_RETURN_SERVER (RequestReturnServerPacket)
		register(218, CM_GET_HOUSE_BIDS.class, State.IN_GAME); // C_REQUEST_AUCTION_LIST (RequestAuctionList)
		register(219, CM_REGISTER_HOUSE.class, State.IN_GAME); // C_REQUEST_AUCTION_REGISTER (&LAB_140642310)
		// register(220, ); // C_REQUEST_AUCTION_CANCEL
		register(221, CM_PLACE_BID.class, State.IN_GAME); // C_REQUEST_AUCTION_BET (RequestAuctionBet)
		register(222, CM_HOUSE_TELEPORT.class, State.IN_GAME); // C_REQUEST_HOUSING_TELEPORT (RequestHousingTeleport)
		register(223, CM_HOUSE_PAY_RENT.class, State.IN_GAME); // C_REQUEST_HOUSING_CHARGE_FEE (RequestHousingChargeFee)
		register(224, CM_USE_HOUSE_OBJECT.class, State.IN_GAME); // C_USE_HOUSING_OBJECT (UseHousingObjectPacket)
		register(225, CM_RELEASE_OBJECT.class, State.IN_GAME); // C_CANCEL_USE_HOUSING_OBJECT (CancelUseHousingObjectPacket)
		register(226, CM_HOUSE_OPEN_DOOR.class, State.IN_GAME); // C_USE_HOUSING_DOOR (UseHousingDoorPacket)
		// register(227, CM_IN_GAME_SHOP_INFO.class, State.IN_GAME); // C_REQUEST_WEBNOTIFY_CLEAR (WebNotifyClearPacket)
		// register(228, ); // C_HOUSING_REFRESH_TOKEN_REQ (HousingRefreshTokenReqPacket)
		register(229, CM_GF_WEBSHOP_TOKEN_REQUEST.class, State.IN_GAME); // C_GF_WEBSHOP_TOKEN_REQ (GFWebshopTokenReqPacket)
		register(230, CM_SHOW_FRIENDLIST.class, State.IN_GAME); // C_OFFLINE_BUDDY_LIST (OfflineBuddyList)
		// register(231, ); // C_ANSWER_OFFLINE_BUDDY_REQUEST (AnswerOfflineBuddy)
		register(232, CM_CHALLENGE_LIST.class, State.IN_GAME); // C_CHALLENGE_TASK (&LAB_140645410)
		register(233, CM_BONUS_TITLE.class, State.IN_GAME); // C_CHANGE_ATTR_TITLE (ChangeAttrTitlePacket)
		register(234, CM_USE_CHARGE_SKILL.class, State.IN_GAME); // C_FIRE_CHARGE_SKILL (FUN_14060ed30)
		register(235, CM_TUNE.class, State.IN_GAME); // C_IDENTIFY_ITEM (IdentifyItem)
		register(236, CM_SELECT_DECOMPOSABLE.class, State.IN_GAME); // C_SELECT_DISASSEMBLY_ITEM (&LAB_140646480)
		register(237, CM_MEGAPHONE.class, State.IN_GAME); // C_MEGAPHONE (MegaphonePacket)
		register(238, CM_TUNE_RESULT.class, State.IN_GAME); // C_ANSWER_REIDENTIFY (AnswerReidentifyPacket)
		register(239, CM_FRIEND_SET_MEMO.class, State.IN_GAME); // C_CHANGE_BUDDY_MEMO (FUN_140647090)
		register(240, CM_UNWRAP_ITEM.class, State.IN_GAME); // C_UNPACK_ITEM (UnpackItemPacket)
		// register(241, ); // C_REQUEST_NP_LOGIN_GAMESVR
		// register(242, ); // C_REQUEST_NP_CONSUME_TOKEN
		// register(243, ); // C_REQUEST_NP_AUTH_TOKEN
		register(244, CM_BIND_POINT_TELEPORT.class, State.IN_GAME);// C_HOTSPOT
		// register(245, ); // C_ACCUSE_CHAT_SPAMMER
		register(246, CM_UPGRADE_ARCADE.class, State.IN_GAME); // C_GOTCHA_REQUEST
		register(247, CM_ITEM_PURIFICATION.class, State.IN_GAME); // C_ITEM_UPGRADE
		register(248, CM_ATREIAN_PASSPORT.class, State.IN_GAME); // C_REQ_LOGIN_EVENT_REWARD
		// register(249, ); // C_REQ_REGISTER_MONEY_TRADE
	}

	@Override
	protected int readOpcode(ByteBuf data) {
		int opcode = Crypt.decodeClientPacketOpcode(data.readUnsignedShortLE());
		data.skipBytes(3); // skip static code (short) and secondary opcode (byte)
		return opcode;
	}

	@Override
	protected void logUnknownPacket(AionConnection client, int opcode, ByteBuf data) {
		client.sendUnknownClientPacketInfo(opcode);
		super.logUnknownPacket(client, opcode, data);
	}

	@Override
	protected boolean shouldLogUnknownOrInvalidPacket(Class<? extends AionClientPacket> packetClass, AionConnection client) {
		if (client.getState() == State.AUTHED && (packetClass == CM_FIND_GROUP.class || packetClass == CM_GET_HOUSE_BIDS.class))
			return false; // the client resets all UI tabs when returning to character selection, unintentionally triggering these packets
		return super.shouldLogUnknownOrInvalidPacket(packetClass, client);
	}

	public static AionClientPacket tryCreatePacket(ByteBuf data, AionConnection client) {
		return INSTANCE.createPacket(data, client);
	}
}
