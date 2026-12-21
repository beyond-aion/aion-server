/*
 * Copyright (c) 2009-2010 jMonkeyEngine
 * All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are
 * met:
 *
 * * Redistributions of source code must retain the above copyright
 *   notice, this list of conditions and the following disclaimer.
 *
 * * Redistributions in binary form must reproduce the above copyright
 *   notice, this list of conditions and the following disclaimer in the
 *   documentation and/or other materials provided with the distribution.
 *
 * * Neither the name of 'jMonkeyEngine' nor the names of its contributors
 *   may be used to endorse or promote products derived from this software
 *   without specific prior written permission.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS
 * "AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED
 * TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR
 * PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT OWNER OR
 * CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL,
 * EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO,
 * PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR
 * PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF
 * LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING
 * NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS
 * SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */

package com.aionemu.gameserver.geoEngine.scene;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import com.aionemu.gameserver.geoEngine.bounding.BoundingBox;
import com.aionemu.gameserver.geoEngine.bounding.BoundingVolume;
import com.aionemu.gameserver.geoEngine.collision.Collidable;
import com.aionemu.gameserver.geoEngine.collision.CollisionIntention;
import com.aionemu.gameserver.geoEngine.collision.CollisionResults;
import com.aionemu.gameserver.geoEngine.math.Matrix3f;
import com.aionemu.gameserver.geoEngine.math.Ray;
import com.aionemu.gameserver.geoEngine.math.Vector3f;

/**
 * <code>Node</code> defines an internal node of a scene graph. The internal node maintains a collection of children and
 * handles merging said children into a single bound to allow for very fast culling of multiple nodes. Node allows for
 * any number of children to be attached.
 * 
 * @author Mark Powell
 * @author Gregg Patton
 * @author Joshua Slack
 */
public non-sealed class Node extends Spatial implements Cloneable {

	private static final Spatial[] EMPTY = new Spatial[0];

	/**
	 * This node's bounding volume relative to the world.
	 */
	protected BoundingVolume worldBound;

	/**
	 * This node's children.
	 */
	protected Spatial[] children = EMPTY;

	protected byte collisionIntentions;

	/**
	 * Do not use this constructor. Serialization purposes only.
	 */
	protected Node() {
	}

	/**
	 * Constructor instantiates a new <code>Node</code> with a default empty list for containing children.
	 * 
	 * @param name
	 *          the name of the scene element. This is required for identification and comparision purposes.
	 */
	public Node(String name) {
		super(name);
		collisionIntentions = CollisionIntention.ALL.getId();
	}

	/**
	 * <code>getQuantity</code> returns the number of children this node maintains.
	 * 
	 * @return the number of children this node maintains.
	 */
	public int getQuantity() {
		return children.length;
	}

	/**
	 * <code>getTriangleCount</code> returns the number of triangles contained in all sub-branches of this node that
	 * contain geometry.
	 * 
	 * @return the triangle count of this branch.
	 */
	@Override
	public int getTriangleCount() {
		int count = 0;
		if (children != null) {
			for (Spatial child : children) {
				count += child.getTriangleCount();
			}
		}

		return count;
	}

	/**
	 * <code>getVertexCount</code> returns the number of vertices contained in all sub-branches of this node that contain
	 * geometry.
	 * 
	 * @return the vertex count of this branch.
	 */
	@Override
	public int getVertexCount() {
		int count = 0;
		if (children != null) {
			for (Spatial child : children) {
				count += child.getVertexCount();
			}
		}

		return count;
	}

	/**
	 * <code>attachChild</code> attaches a child to this node. This node becomes the child's parent. The current number of
	 * children maintained is returned. <br>
	 * If the child already had a parent it is detached from that former parent.
	 * 
	 * @param child
	 *          the child to attach to this node.
	 * @return the number of children maintained by this node.
	 * @throws NullPointerException
	 *           If child is null.
	 */
	public int attachChild(Spatial child) {
		if (child == null)
			throw new NullPointerException();

		if (child.getParent() != this && child != this) {
			if (child.getParent() != null) {
				child.getParent().detachChild(child);
			}
			child.setParent(this);
			Spatial[] updated = Arrays.copyOf(children, children.length + 1);
			updated[children.length] = child;
			children = updated;
		}

		return children.length;
	}

	public void attachChildren(List<Spatial> newChildren) {
		if (newChildren.isEmpty())
			return;
		int offset = children.length;
		Spatial[] updated = Arrays.copyOf(children, offset + newChildren.size());
		for (int i = 0; i < newChildren.size(); i++) {
			Spatial child = newChildren.get(i);
			child.setParent(this);
			updated[offset + i] = child;
		}
		children = updated;
	}

	/**
	 * <code>detachChild</code> removes a given child from the node's list. This child will no longe be maintained.
	 * 
	 * @param child
	 *          the child to remove.
	 * @return the index the child was at. -1 if the child was not in the list.
	 */
	public int detachChild(Spatial child) {
		if (child == null)
			throw new NullPointerException();

		if (child.getParent() == this) {
			for (int i = 0; i < children.length; i++) {
				if (children[i] == child) {
					detachChildAt(i);
					return i;
				}
			}
		}

		return -1;
	}

	/**
	 * <code>detachChild</code> removes a given child from the node's list. This child will no longe be maintained. Only
	 * the first child with a matching name is removed.
	 * 
	 * @param childName
	 *          the child to remove.
	 * @return the index the child was at. -1 if the child was not in the list.
	 */
	public int detachChildNamed(String childName) {
		if (childName == null)
			throw new NullPointerException();

		for (int x = 0; x < children.length; x++) {
			if (childName.equals(children[x].getName())) {
				detachChildAt(x);
				return x;
			}
		}
		return -1;
	}

	/**
	 * <code>detachChildAt</code> removes a child at a given index. That child is returned for saving purposes.
	 * 
	 * @param index
	 *          the index of the child to be removed.
	 * @return the child at the supplied index.
	 */
	public Spatial detachChildAt(int index) {
		Spatial child = children[index];
		if (children.length == 1) {
			children = EMPTY;
		} else {
			Spatial[] updated = new Spatial[children.length - 1];
			System.arraycopy(children, 0, updated, 0, index);
			System.arraycopy(children, index + 1, updated, index, children.length - index - 1);
			children = updated;
		}
		if (child != null) {
			child.setParent(null);
		}
		return child;
	}

	/**
	 * <code>detachAllChildren</code> removes all children attached to this node.
	 */
	public void detachAllChildren() {
		for (Spatial child : children) {
			if (child != null)
				child.setParent(null);
		}
		children = EMPTY;
	}

	/**
	 * <code>getChild</code> returns a child at a given index.
	 * 
	 * @param i
	 *          the index to retrieve the child from.
	 * @return the child at a specified index.
	 */
	public Spatial getChild(int i) {
		return children[i];
	}

	/**
	 * <code>getChild</code> returns the first child found with exactly the given name (case sensitive.)
	 * 
	 * @param name
	 *          the name of the child to retrieve. If null, we'll return null.
	 * @return the child if found, or null.
	 */
	public Spatial getChild(String name) {
		if (name == null)
			return null;

		for (Spatial child : children) {
			if (name.equals(child.getName())) {
				return child;
			} else if (child instanceof Node) {
				Spatial out = ((Node) child).getChild(name);
				if (out != null) {
					return out;
				}
			}
		}
		return null;
	}

	/**
	 * determines if the provided Spatial is contained in the children list of this node.
	 * 
	 * @param spat
	 *          the child object to look for.
	 * @return true if the object is contained, false otherwise.
	 */
	public boolean hasChild(Spatial spat) {
		for (Spatial child : children) {
			if (child == spat || (child instanceof Node node && node.hasChild(spat)))
				return true;
		}
		return false;
	}

	/**
	 * @return an array containing all children to this node
	 */
	public Spatial[] getChildren() {
		return children;
	}

	public void childChange(Geometry geometry, int index1, int index2) {
		// just pass to parent
		if (parent != null) {
			parent.childChange(geometry, index1, index2);
		}
	}

	protected boolean canCollide(CollisionResults results) {
		return true;
	}

	public int collideWithNoBoundCheck(Ray ray, float tMin, float tMax, CollisionResults results) {
		if (!canCollide(results))
			return 0;
		if (children.length == 1 && children[0] instanceof Geometry g)
			return (g.getCollisionIntentions() & results.getIntentions()) == 0 ? 0 : g.collideWithClipped(ray, tMin, tMax, results);
		return collideChildren(ray, results);
	}

	public int collideWithNoBoundCheck(Collidable other, CollisionResults results) {
		if (!canCollide(results))
			return 0;
		return collideChildren(other, results);
	}

	private int collideChildren(Collidable other, CollisionResults results) {
		int total = 0;
		for (Spatial child : children) {
			if (child instanceof Geometry && (child.getCollisionIntentions() & results.getIntentions()) == 0)
				continue;
			total += child.collideWith(other, results);
			if (total > 0 && results.isOnlyFirst())
				break;
		}
		return total;
	}

	@Override
	public int collideWith(Collidable other, CollisionResults results) {
		if ((getCollisionIntentions() & results.getIntentions()) == 0)
			return 0;
		if (other instanceof Ray ray && (worldBound == null || !worldBound.intersects(ray)))
			return 0;
		return collideWithNoBoundCheck(other, results);
	}

	/**
	 * Returns flat list of Spatials implementing the specified class AND with name matching the specified pattern. </P>
	 * <P>
	 * Note that we are <i>matching</i> the pattern, therefore the pattern must match the entire pattern (i.e. it behaves
	 * as if it is sandwiched between "^" and "$"). You can set regex modes, like case insensitivity, by using the (?X) or
	 * (?X:Y) constructs.
	 * </P>
	 * <P>
	 * By design, it is always safe to code loops like:<CODE><PRE>
	 *     for (Spatial spatial : node.descendantMatches(AClass.class, "regex"))
	 * </PRE></CODE>
	 * </P>
	 * <P>
	 * "Descendants" does not include self, per the definition of the word. To test for descendants AND self, you must do
	 * a <code>node.matches(aClass, aRegex)</code> + <code>node.descendantMatches(aClass, aRegex)</code>.
	 * <P>
	 * 
	 * @param spatialSubclass
	 *          Subclass which matching Spatials must implement. Null causes all Spatials to qualify.
	 * @param nameRegex
	 *          Regular expression to match Spatial name against. Null causes all Names to qualify.
	 * @return Non-null, but possibly 0-element, list of matching Spatials (also Instances extending Spatials).
	 * @see java.util.regex.Pattern
	 * @see Spatial#matches(Class<? extends Spatial>, String)
	 */
	@SuppressWarnings("unchecked")
	public <T extends Spatial> List<T> descendantMatches(Class<T> spatialSubclass, String nameRegex) {
		List<T> newList = new ArrayList<>();
		if (getQuantity() < 1)
			return newList;
		for (Spatial child : children) {
			if (child.matches(spatialSubclass, nameRegex))
				newList.add((T) child);
			if (child instanceof Node)
				newList.addAll(((Node) child).descendantMatches(spatialSubclass, nameRegex));
		}
		return newList;
	}

	/**
	 * Convenience wrapper.
	 * 
	 * @see #descendantMatches(Class<? extends Spatial>, String)
	 */
	public <T extends Spatial> List<T> descendantMatches(Class<T> spatialSubclass) {
		return descendantMatches(spatialSubclass, null);
	}

	/**
	 * Convenience wrapper.
	 * 
	 * @see #descendantMatches(Class<? extends Spatial>, String)
	 */
	public <T extends Spatial> List<T> descendantMatches(String nameRegex) {
		return descendantMatches(null, nameRegex);
	}

	@Override
	public void setModelBound(BoundingVolume modelBound) {
		if (children != null) {
			for (Spatial child : children) {
				child.setModelBound(modelBound != null ? modelBound.clone(null) : null);
			}
		}
	}

	@Override
	public void updateModelBound() {
		if (children != null) {
			for (Spatial child : children)
				child.updateModelBound();
		}
		mergeChildBounds();
	}

	public BoundingVolume getWorldBound() {
		return worldBound;
	}

	public void clearWorldBound() {
		worldBound = null;
	}

	public void mergeChildBounds() {
		BoundingVolume resultBound = null;
		BoundingBox scratch = null;
		if (children != null) {
			for (Spatial child : children) {
				BoundingVolume childBound;
				if (child instanceof Geometry geometry) {
					if (scratch == null)
						scratch = new BoundingBox();
					childBound = geometry.computeWorldBound(scratch);
				} else if (child instanceof Node node) {
					childBound = node.getWorldBound();
					if (childBound == null) {
						node.updateModelBound();
						childBound = node.getWorldBound();
					}
				} else {
					childBound = null;
				}
				if (childBound != null) {
					if (resultBound != null)
						resultBound.mergeLocal(childBound);
					else
						resultBound = childBound.clone(this.worldBound);
				}
			}
		}
		this.worldBound = resultBound;
	}

	@Override
	public void setTransform(Matrix3f rotation, Vector3f loc, Vector3f scale) {
		if (children != null) {
			for (Spatial child : children) {
				child.setTransform(rotation, loc, scale);
			}
		}
	}

	public void copyFrom(Node source) throws CloneNotSupportedException {
		this.name = source.name;
		this.collisionIntentions = source.collisionIntentions;
		copyChildrenFrom(source);
	}

	protected void copyChildrenFrom(Node source) throws CloneNotSupportedException {
		if (source.children.length == 0) {
			children = EMPTY;
			return;
		}
		Spatial[] copy = new Spatial[source.children.length];
		for (int i = 0; i < copy.length; i++) {
			Spatial cloned = source.children[i].clone();
			cloned.setParent(this);
			copy[i] = cloned;
		}
		children = copy;
	}

	@Override
	public Node clone() throws CloneNotSupportedException {
		Node node = new Node(name);
		node.collisionIntentions = collisionIntentions;
		node.copyChildrenFrom(this);
		return node;
	}

	@Override
	public byte getCollisionIntentions() {
		return this.collisionIntentions;
	}

	@Override
	public void setCollisionIntentions(byte collisionIntentions) {
		this.collisionIntentions = collisionIntentions;
	}
}
