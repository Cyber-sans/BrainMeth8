# BrainMeth to-do list

Ideas and planned changes that haven't been built yet. Each item has the idea as it was given, then open questions to settle before building.

## Server housekeeping

- [ ] Clear the local edit to `compose.yaml` on cropduster (`git diff compose.yaml` in `/srv/minecraft/brainmeth/server-1211`), then deploy. This deploy adds Fish 'N' Ships + Hybrid API and makes the 4-core CPU cap permanent.

## The great rebalancing

Right now the server is "balanced" because two extremes cancel out: mobs are very tanky, and players are close to invincible. Pull both back together, one change per deploy, so the effect of each change is visible.

- [ ] **Cap wine Resistance at IV (80%).** Resistance V and above is full immunity in vanilla, so aged apple wine (Resistance VI) makes players unkillable. Clamp the Resistance level from wines in brainmeth-core. Other wines keep their full strength.
- [ ] **Exponential wine aging.** Vinery's aging is linear (by default +1 level every 144 game days, about 48 hours of uptime, up to +5). Replace the formula in brainmeth-core so each level takes twice as long as the last (level 5 after about 62 days of uptime instead of 10). The formula is worked out every time a wine is drunk, so this also applies to wine already stockpiled. Warn players before it goes live.
- [ ] **Mob difficulty.** Improved Mobs grows 0.5 per day up to 200. Dial this back once wines no longer make players immortal.
- [ ] **Sonorous staff.** Tone down alongside the mob health change, not before it.
- [ ] **Blimp.** Halve its speed as a first step. Elytras can't take Mending or Unbreaking so that easy fast flight isn't trivial; the blimp shouldn't undercut that.
- [ ] **Charged ender pearl.** Leave as is. Rare and powerful is fine.

## New legendary items

### Gamer Girl Bathwater (bounty reward)
A throwable splash bottle that gives the target every negative effect for a short time.
- Effects: Slowness, Mining Fatigue, Weakness, Hunger, Nausea, Blindness, Darkness, Poison, Wither, Glowing, a short Levitation (2-3 s), Infested, Oozing, Weaving, Unluck.
- Leave out Instant Damage (too close to an instant kill).
- Omens (Bad/Raid/Trial Omen) left out by default because a splashed player can trigger a raid at their own base. Possible extra: a small chance of Raid Omen per throw, "in the name of Golb".
- Durations around 8-10 s. Single use.
- Drinking it yourself gives you the lot, still without Instant Damage.

### Anti-Gravity Boots
Iron boots enchanted with "Anti-Gravity". They oppose gravity while worn, and wearing them uses durability. Can't be upgraded or repaired in an anvil.
- Open: what exactly does "oppose gravity" mean? Options: permanent slow falling, a gentle float upward while sneaking/jumping, or reversed gravity (walk up and stay up).
- Open: how fast does durability drain (per second worn, or only while the effect is doing something)? Iron boots have 195 durability.
- Block: anvil repair, Mending, Unbreaking, smithing into diamond/netherite, and grindstone removal of the enchantment.

### Magneto Repulsion Device
A placeable lightning rod made of copper. When placed, it pushes players away from it with a force equal to Minecraft gravity, dropping off with distance, inside a limited area. If it sits inside a 5x5x5 cube of copper, its strength and range double. It lasts one minute, then breaks permanently.
- Open: does it push all entities or only players? Does it affect the person who placed it?
- Open: base radius (suggest about 6 blocks, 12 with the copper cube).
- Open: does the 5x5x5 copper cube have to be solid, or a hollow shell? Any copper variant (cut, waxed, oxidised)?
- Open: how is it obtained (bounty reward, crafted)?

### Thor's Hammer
A mace enchanted with "God of Thunder".
- Picking it up: if you are not worthy you can't move while holding it. Worthy means having more than 15 XP. The rule is never shown. On pickup the player gets a private message: "Only an experienced warrior can wield this", plus whether they are worthy.
- Hitting an entity or block: very high damage, an explosion equal to one TNT, and three lightning bolts. One always strikes the wielder; the other two strike two other nearby entities if there are any, otherwise random nearby blocks.
- Every hit raises the XP needed to be worthy by one.
- Open: "15 XP points" is tiny (about level 2). Did you mean 15 XP levels? Points vs levels changes the whole balance.
- Open: does the TNT explosion break blocks? On a griefing server that turns every swing into terrain damage. Suggest: damages entities but doesn't break blocks.
- Open: lightning on the wielder plus their own TNT blast every hit could kill them. Is that the point (a cursed weapon), or should the wielder be immune to their own explosion?
- Open: is the rising requirement per player or stored on the hammer? If it's on the hammer, passing it to a friend doesn't reset it.
- Open: can it be dropped while frozen (unworthy)? Otherwise an unworthy player is stuck until they die.

### Splash Potion of STD
Splash it on someone and for the next 15 real-life minutes they are contagious. Hitting another player passes it on. Each newly infected player gets their own fresh 15-minute timer; the original carrier's timer keeps counting down as normal.
- Open: what does having it actually do? Ideas: random Nausea every so often, mild Weakness, a visible particle so others know to stay away, a chat message to the victim when they catch it.
- Open: can you be reinfected straight after it wears off, or is there an immunity period?
- Open: does it spread to mobs and villagers, or only players?
- Open: is there a cure (for example milk does nothing, but a specific item or wine clears it)?
