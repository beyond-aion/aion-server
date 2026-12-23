/*
 * DB changes since 620fc69 (18.11.2026)
 */

ALTER TABLE `player_pets`
	ADD COLUMN `color` int NOT NULL DEFAULT '0' AFTER `decoration`,
	ADD COLUMN `face` int NOT NULL DEFAULT '0' AFTER `color`,
	ADD COLUMN `head` int NOT NULL DEFAULT '0' AFTER `face`;

ALTER TABLE `player_pets`
	DROP COLUMN `mood_started`,
	DROP COLUMN `counter`,
	DROP COLUMN `mood_cd_started`,
	DROP COLUMN `gift_cd_started`,
	DROP COLUMN `despawn_time`;

CREATE TABLE IF NOT EXISTS `player_studio_scripts` (
  `player_id` int NOT NULL,
  `script_id` tinyint NOT NULL,
  `script` blob NOT NULL,
  `uncompressed_size` int NOT NULL,
  PRIMARY KEY (`player_id`,`script_id`),
  CONSTRAINT `player_studio_scripts_player_fk` FOREIGN KEY (`player_id`) REFERENCES `players` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE `house_bids`
	ADD COLUMN `step` bigint NOT NULL DEFAULT '100000' AFTER `bid`;

ALTER TABLE `players`
	ADD COLUMN `hotspot_cooldown_end` bigint NOT NULL DEFAULT '0' AFTER `world_owner`;
