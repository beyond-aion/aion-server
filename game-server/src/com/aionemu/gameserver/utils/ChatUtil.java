package com.aionemu.gameserver.utils;

import java.awt.Color;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.aionemu.gameserver.configs.administration.AdminConfig;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.ChatType;
import com.aionemu.gameserver.model.Race;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.templates.VisibleObjectTemplate;
import com.aionemu.gameserver.network.aion.clientpackets.AbstractGmCommandPacket;
import com.aionemu.gameserver.network.aion.serverpackets.SM_MESSAGE;
import com.aionemu.gameserver.network.aion.serverpackets.SM_QUESTION_WINDOW;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.world.World;
import com.aionemu.gameserver.world.WorldMap;
import com.aionemu.gameserver.world.WorldPosition;
import com.aionemu.gameserver.world.geo.GeoService;

/**
 * @author antness, Neon
 */
public class ChatUtil {

	private static final char ASMO_NAME_PREFIX = '\uE053';
	private static final char ELYOS_NAME_PREFIX = '\uE052';
	private static final char CONTINUATION_MARK = '\u200B'; // zero-width space, which our client mod detects to skip the chat time prefix
	private static final Pattern PLAIN_ASCII_NAME_PATTERN = Pattern.compile("^[A-Za-z]+$");

	/**
	 * @see #color(String, int, int, int)
	 */
	public static String color(String message, Color color) {
		if (color == null)
			color = Color.WHITE;

		return color(message, color.getRed(), color.getGreen(), color.getBlue());
	}

	/**
	 * @see #color(String, int, int, int)
	 */
	public static String color(String message, int rgb) {
		return color(message, (rgb & 0xFF0000) >> 16, (rgb & 0xFF00) >> 8, rgb & 0xFF);
	}

	/**
	 * This creates a colored text message.<br>
	 * Does not work in public chats. The valid message length is limited. In fact the message limit depends on the length of the internal link
	 * parameters, the whole link becomes invalid when exceeding x characters.
	 * 
	 * @param r
	 *          red component (0-255)
	 * @param g
	 *          green component (0-255)
	 * @param b
	 *          blue component (0-255)
	 * @return The color encoded message.
	 */
	public static String color(String message, int r, int g, int b) {
		return "[color:%s;%s %s %s]".formatted(message, format(r / 255f), format(g / 255f), format(b / 255f));
	}

	/**
	 * @return Formatted string for the client to display the corresponding text for male/female characters. The provided male string must not contain
	 *         spaces, otherwise only the part after the last space will be replaced. Does not work in {@link SM_MESSAGE}
	 */
	public static String genderize(String wordForMales, String textForFemales) {
		return "%s[f:\"%s\"]".formatted(wordForMales, textForFemales);
	}

	/**
	 * @return A clickable character name for system {@link ChatType chat types}.<br>
	 */
	public static String charName(Player player) {
		return "[charname:%s;1 1 1]".formatted(player.getName(true)); // the 3 parameters are color values, but the client doesn't render them
	}

	/**
	 * @return String identifier for the localized client string with the given ID.<br/>
	 *         The client will display the corresponding localized message instead of the string identifier. This works with {@link SM_MESSAGE} (only if
	 *         the senderObjectId is 0), {@link SM_SYSTEM_MESSAGE} and {@link SM_QUESTION_WINDOW},
	 */
	public static String l10n(int l10nId) {
		if (l10nId == 0)
			return null;
		l10nId = l10nId << 1 | 1; // client wants the rightmost bit = 1, followed by the id (effectively = l10nId * 2 + 1)
		String idAsFourBytesString = new String(new char[] { (char) (l10nId & 0xFFFF), (char) ((l10nId >>> 16) & 0xFFFF) });
		return "$" + idAsFourBytesString;
	}

	/**
	 * @see #path(String, int)
	 */
	public static String path(VisibleObject object, boolean withIdInName) {
		return path(object.getObjectTemplate(), withIdInName);
	}

	/**
	 * @see #path(String, int)
	 */
	public static String path(int npcId, boolean withIdInName) {
		VisibleObjectTemplate template = DataManager.NPC_DATA.getNpcTemplate(npcId);
		if (template != null)
			return path(template, withIdInName);
		else
			return path(withIdInName ? "Unknown ID " + npcId : "Unknown ID", npcId);
	}

	private static String path(VisibleObjectTemplate template, boolean withIdInName) {
		String name = template.getL10n();
		if (name == null)
			name = template.getName();
		if (withIdInName)
			name = name + " | " + template.getTemplateId();
		return path(name, template.getTemplateId());
	}

	/**
	 * @return The objects spawn point link, based on its localized name (client does a lookup in its current language)
	 */
	public static String path(String npcName) {
		return "[where:%s]".formatted(npcName);
	}

	/**
	 * @return The objects spawn point link, based on its ID.
	 */
	public static String path(String linkName, int npcId) {
		return "[where:%s;%d]".formatted(linkName, npcId);
	}

	public static String position(String label, WorldPosition pos) {
		return position(label, pos.getMapId(), pos.getX(), pos.getY(), pos.getZ());
	}

	public static String position(String label, long worldId, float x, float y, float z) {
		byte subId = 0;
		if (worldId == 400010000) { // abyss map
			if (z > 1800 && z < 2800 && x > 1600 && x < 2700 && y > 1400 && y < 2500)
				subId = 2; // core
			else if (z > 2250)
				subId = 3; // upper
			else
				subId = 1; // lower
		}
		return "[pos:%s;%d %s %s %s %d]".formatted(label, worldId, format(x), format(y), format(z), subId);
	}

	/**
	 * @param posLink
	 *          can be an Aion link like "{@code [pos:Teleporter;0 400010000 2128.8 1924.3 0.0 2]}"
	 * @return The {@link WorldPosition} or null if input was invalid.
	 */
	public static WorldPosition getPosition(String posLink) {
		if (posLink == null || !posLink.startsWith("[pos:"))
			return null;

		int startIndex = posLink.indexOf(";") + 1;
		int endIndex = posLink.indexOf("]");
		if (startIndex <= 0 || startIndex >= endIndex)
			return null;
		String[] posStr = posLink.substring(startIndex, endIndex).trim().split("\\h+");
		if (posStr[0].equals("0") || posStr[0].equals("1")) // if present, strip ely/asmo language restriction flag (0 = ely only, 1 = asmo only)
			posStr = Arrays.copyOfRange(posStr, 1, posStr.length);

		if (posStr.length < 3)
			return null;

		int mapAndInstanceId = Integer.parseInt(posStr[0]);
		float x = Float.parseFloat(posStr[1]);
		float y = Float.parseFloat(posStr[2]);
		float z = posStr.length > 3 ? Float.parseFloat(posStr[3]) : 0; // client always creates position links with z = 0
		int layer = posStr.length > 4 ? Integer.parseInt(posStr[4]) : 0;
		Integer zSearchOffset = null;
		if (layer > 0 && z == 0 && mapAndInstanceId == 400010000) { // abyss
			switch (layer) {
				case 1: // lower
					z = 1700f;
					break;
				case 2: // core
					z = 2350f;
					break;
				case 3: // upper
					z = 2950f;
					break;
			}
			zSearchOffset = -250;
		}

		return parsedCoordsToWorldPosition(mapAndInstanceId, x, y, z == 0 ? null : z, zSearchOffset);
	}

	public static WorldPosition parsedCoordsToWorldPosition(int mapAndInstanceId, float x, float y, Float z, Integer zSearchOffset) {
		int instanceId = mapAndInstanceId % 10000;
		int mapId = mapAndInstanceId;
		if (instanceId > 0)
			mapId -= instanceId;
		WorldMap map = World.getInstance().getWorldMap(mapId);
		if (map == null)
			return null;
		instanceId += 1; // client counts instanceIds starting at 0, but on server side it starts at 1 (TODO change server side)
		if (instanceId > 1 && !map.getAvailableInstanceIds().contains(instanceId))
			instanceId = 1;
		float geoZ;
		if (z == null)
			geoZ = GeoService.getInstance().getZ(mapId, x, y, 4000, 0, instanceId);
		else if (zSearchOffset == null)
			geoZ = GeoService.getInstance().getZ(mapId, x, y, z, instanceId); // search relative to input z (max diff = z ±2)
		else
			geoZ = GeoService.getInstance().getZ(mapId, x, y, z, z + zSearchOffset, instanceId);

		if (!Float.isNaN(geoZ))
			z = geoZ;

		return z == null ? null : World.getInstance().createPosition(mapId, x, y, z, (byte) 0, instanceId);
	}

	public static String item(int itemId) {
		return "[item:%d]".formatted(itemId);
	}

	/**
	 * @return A tag that prints the localized item name in chat.<br>
	 * The playerName parameter is relevant for crafted items that carry the player's name, such as {@code [item_ex:100200836;Ownername]}.
	 */
	public static String itemName(int itemId, String playerName) {
		return "[item_ex:%d;%s]".formatted(itemId, playerName);
	}

	public static String recipe(int recipeId) {
		return "[recipe:%d]".formatted(recipeId);
	}

	/**
	 * @return A tag that prints the localized recipe name in chat.<br>
	 * The playerName parameter is relevant for recipes that carry the player's name, such as {@code [recipe_ex:155006741;Ownername]}.
	 */
	public static String recipeName(int recipeId, String playerName) {
		return "[recipe_ex:%d;%s]".formatted(recipeId, playerName);
	}

	public static String quest(int questId) {
		return "[quest:%d]".formatted(questId);
	}

	/**
	 * @param itemStr
	 *          can be ID string or Aion link like "{@code [item: 100000094]}"
	 * @return The item ID or 0 if {@code itemStr} did not contain a valid ID.
	 */
	public static int getItemId(String itemStr) {
		return getIdFromString(itemStr, "item", "1[0-9]{8}");
	}

	/**
	 * @param questStr
	 *          can be ID string or Aion link like "{@code [quest: 1006]}"
	 * @return The quest ID or 0 if {@code questStr} did not contain a valid ID.
	 */
	public static int getQuestId(String questStr) {
		return getIdFromString(questStr, "quest", "[1-9][0-9]{3,4}");
	}

	private static int getIdFromString(String input, String linkAccessor, String validationPattern) {
		if (input == null)
			return 0;

		if (input.startsWith("[" + linkAccessor + ":"))
			input = input.substring(linkAccessor.length() + 2).trim();

		Matcher m = Pattern.compile("^(" + validationPattern + ")(?:[^\\d][^\\[]*\\]?$|$)").matcher(input);
		if (m.find())
			return Integer.parseInt(m.group(1));

		return 0;
	}

	/**
	 * @return The character name without custom tags.
	 */
	public static String getRealCharName(String name) {
		return getRealCharName(name, false);
	}

	public static String getRealCharName(String name, boolean nameIsFromGMCommand) {
		// don't perform expensive checks if name is already qualified
		if (name.isBlank() || PLAIN_ASCII_NAME_PATTERN.matcher(name).matches())
			return Util.convertName(name);

		boolean replaceUnsupportedCommandChars = nameIsFromGMCommand && name.contains(AbstractGmCommandPacket.UNSUPPORTED_COMMAND_CHAR_PLACEHOLDER);
		char firstChar = name.charAt(0);
		if (firstChar == ASMO_NAME_PREFIX || firstChar == ELYOS_NAME_PREFIX)
			name = name.substring(1);

		String nameFlag = "%s";
		for (String nameFormat : AdminConfig.NAME_TAGS) {
			int nameStartIndex = nameFormat.indexOf(nameFlag);
			if (nameStartIndex == -1)
				continue;
			String namePrefix = nameFormat.substring(0, nameStartIndex);
			String nameSuffix = nameFormat.substring(nameStartIndex + nameFlag.length());
			if (replaceUnsupportedCommandChars) {
				namePrefix = AbstractGmCommandPacket.replaceUnsupportedCommandChars(namePrefix);
				nameSuffix = AbstractGmCommandPacket.replaceUnsupportedCommandChars(nameSuffix);
			}
			if ((!namePrefix.isEmpty() || !nameSuffix.isEmpty()) && name.length() >= namePrefix.length() + nameSuffix.length()
				&& name.startsWith(namePrefix) && name.endsWith(nameSuffix)) {
				name = name.substring(namePrefix.length(), name.length() - nameSuffix.length());
				break;
			}
		}

		return Util.convertName(name);
	}

	/**
	 * @return The player name with an icon in front to distinguish between elyos and asmodians. Only added if the reader is a staff member.
	 */
	public static String toFactionPrefixedName(Player reader, Player player) {
		String name = player.getName(true);
		if (reader.isStaff())
			name = (player.getRace() == Race.ELYOS ? ELYOS_NAME_PREFIX : ASMO_NAME_PREFIX) + name;
		return name;
	}

	/**
	 * @return The string padded to the given width for display in chat.
	 */
	public static String leftPad(long number, int width) {
		String num = String.valueOf(number);
		if (num.length() >= width)
			return num;
		return "\t".repeat(width - num.length()) + num;
	}

	/**
	 * Splits a chat message into parts that fit within the client's 1022 character display limit.<br>
	 * It makes a best-effort estimate to account for links and l10n identifiers, which often expand into longer rendered text on the client side.<br>
	 * Splitting occurs at a newline or space, if present, to avoid breaking links or words.
	 */
	public static List<String> split(String chatMessage) {
		if (chatMessage.length() <= SM_MESSAGE.MESSAGE_SIZE_LIMIT / 2)
			return List.of(chatMessage);
		List<String> parts = new ArrayList<>();
		for (int start = 0, length = chatMessage.length(); start < length; ) {
			int splitIndex = findSplitIndex(chatMessage, start, length);
			String messagePart = chatMessage.substring(start, splitIndex);
			if (start > 0)
				messagePart = CONTINUATION_MARK + messagePart;
			parts.add(messagePart);
			start = splitIndex;
			if (start < length) {
				char splitChar = chatMessage.charAt(start);
				if (splitChar == ' ' || splitChar == '\n')
					start++;
			}
		}
		return parts;
	}

	private static int findSplitIndex(String chatMessage, int startIndex, int endIndex) {
		// account for the length of the CONTINUATION_MARK if this is a subsequent part (start > 0)
		int estimatedDisplayLength = startIndex > 0 ? 1 : 0;
		int lastNewLineIndex = -1;
		int lastSpaceIndex = -1;
		for (int i = startIndex; i < endIndex; i++) {
			int lengthToAdd = 1;
			switch (chatMessage.charAt(i)) {
				case '\n' -> lastNewLineIndex = i;
				case ' ' -> lastSpaceIndex = i;
				case '$' -> { // check for l10n ID
					if (i + 2 < endIndex && (chatMessage.charAt(i + 1) & 1) == 1) {
						i += 2;
						lengthToAdd += 15; // conservative estimate for the character count of a resolved localized string on the client side
					}
				}
				case '[' -> { // check for any link type, such as [quest:1006], [item:182400001], etc., except color tags which must use their raw length
					if (i + 3 < endIndex && Character.isLowerCase(chatMessage.charAt(i + 1)) && !chatMessage.startsWith("[color:", i)) {
						int linkEndIndex = chatMessage.indexOf(']', i + 2, Math.min(i + 40, endIndex));
						if (linkEndIndex == -1)
							break;
						int colonIndex = chatMessage.indexOf(':', i + 2, linkEndIndex);
						if (colonIndex == -1)
							break;
						int linkLength = linkEndIndex - i;
						i += linkLength;
						lengthToAdd += 30; // conservative estimate for the character count of a rendered chat link on the client side
					}
				}
			}
			estimatedDisplayLength += lengthToAdd;
			if (estimatedDisplayLength >= SM_MESSAGE.MESSAGE_SIZE_LIMIT) {
				if (i == startIndex)
					break;
				if (lastNewLineIndex != -1)
					return lastNewLineIndex;
				if (lastSpaceIndex != -1)
					return lastSpaceIndex;
				return i;
			}
		}
		return endIndex;
	}

	/**
	 * @return True for control characters (e.g. \n or DEL), which the client cannot send via chat or other input fields.
	 */
	public static boolean isInvalidCharacter(int codePoint) {
		return codePoint < 32 && codePoint != '\t' || codePoint == 127;
	}

	private static String format(float number) {
		return BigDecimal.valueOf(number).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
	}
}
