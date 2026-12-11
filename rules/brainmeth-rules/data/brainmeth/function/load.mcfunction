gamerule doInsomnia false
# 4x vanilla minecart speed cap is handled by Brainmeth Core (server-only).
# Prepare temporary pre-launch enclosure; state persists after launch.
function brainmeth:lobby/init
# 2x iron golems (health and damage), applied every 2 seconds.
function brainmeth:golems/buff
# Legendary Tickets: earned once per player from the hardest existing achievements
# (list in rules/brainmeth-rules/LEGENDARY_TICKETS.json). Switched off until an admin runs:
#   scoreboard players set #enabled bm_tickets 1
scoreboard objectives add bm_tickets dummy
