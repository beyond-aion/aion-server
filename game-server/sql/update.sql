/*
 * DB changes since 48ecfb9 (23.12.2026)
 */

ALTER TABLE `player_skills`
	ADD COLUMN `skill_xp` int NOT NULL DEFAULT '0' AFTER `skill_level`;
