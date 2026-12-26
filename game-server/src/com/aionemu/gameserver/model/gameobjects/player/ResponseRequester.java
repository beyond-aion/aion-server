package com.aionemu.gameserver.model.gameobjects.player;

import java.util.concurrent.atomic.AtomicReference;

import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.network.aion.serverpackets.SM_QUESTION_WINDOW;

/**
 * Manages the asking of and responding to {@link SM_QUESTION_WINDOW}. A player can only be asked one question at a time, further requests
 * are refused until the pending one is answered or removed.
 * 
 * @author Ben
 */
public class ResponseRequester {

	private final Player player;
	private final AtomicReference<Request> activeRequest = new AtomicReference<>();

	public ResponseRequester(Player player) {
		this.player = player;
	}

	/**
	 * Attempts to register a handler for the given messageId
	 * 
	 * @param messageId
	 *          id of the request message
	 * @return true if the request was added, false if the player has already been asked another question
	 */
	public boolean putRequest(int messageId, RequestResponseHandler<? extends Creature> handler) {
		if (handler == null)
			return false;
		return activeRequest.compareAndSet(null, new Request(messageId, handler));
	}

	/**
	 * @return true if the player has a question that is not answered yet
	 */
	public boolean hasRequest() {
		return activeRequest.get() != null;
	}

	/**
	 * Responds to the given messageId with the given responseCode
	 * 
	 * @param messageId
	 *          id of the message to respond to
	 * @return true, if there was a request that handled the response, false otherwise
	 */
	public boolean respond(int messageId, int responseCode) {
		Request request = take(messageId);
		if (request == null)
			return false;
		request.handler().handle(player, responseCode);
		return true;
	}

	/**
	 * Automatically responds 0 to the pending request, passing the given player as the responder
	 */
	public void denyAll() {
		Request request = activeRequest.getAndSet(null);
		if (request != null)
			request.handler().handle(player, 0);
	}

	/**
	 * Removes the given response handler, so a response by the player won't work anymore
	 * 
	 * @return boolean indicating if a request was removed
	 */
	public boolean remove(int messageId) {
		return take(messageId) != null;
	}

	private Request take(int messageId) {
		Request request = activeRequest.get();
		if (request == null || request.messageId() != messageId || !activeRequest.compareAndSet(request, null))
			return null;
		return request;
	}

	private record Request(int messageId, RequestResponseHandler<? extends Creature> handler) {}
}
