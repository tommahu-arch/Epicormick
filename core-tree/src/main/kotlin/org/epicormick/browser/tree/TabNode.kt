/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.tree

/**
 * One node of the tab tree. Only the data model exists so far; the close, lock and move rules
 * (with their unit tests) come with build step 2.
 *
 * [openedFrom] is kept apart from [parentId]: it records which tab opened this one, while
 * [parentId] is where the node sits in the tree and can change when the user drags it.
 */
data class TabNode(
    val id: String,
    val parentId: String?,
    val order: Int,
    val collapsed: Boolean = false,
    val locked: Boolean = false,
    val openedFrom: String? = null,
)
