# Trailwright: curved paths and bridges for Minecraft 26.4.1 (Fabric)

## 1. Turn this source into a .jar (free, nothing to install)
1. Make a free account on github.com and create a new repository.
2. Click "uploading an existing file". Drag in everything INSIDE this folder, including `.github`, then Commit.
   (On a Mac press Cmd+Shift+. to see `.github`.)
3. Open the **Actions** tab and wait for the run to finish.
4. Green tick: open the run, download **trailwright-jar** under Artifacts and unzip it.
   Red cross: open the run, copy the error text and send it to Claude.
   No run at all: use Add file > Create new file, name it `.github/workflows/build.yml` and paste that file in.

## 2. Install
Needs Fabric Loader and Fabric API for 26.4.1. Put the .jar in the `mods` folder.
Only the computer running the world needs it. Friends who join do not.

### Getting paths onto an Aternos server
Aternos does not accept uploaded .jar mods, so:
1. Stop the server and download the world (Worlds tab). Keep a copy as a backup.
2. Open it in singleplayer with the same mods as the server, plus Trailwright. Turn cheats on.
3. Build your paths, then upload the world back to Aternos.
Nobody should play on the server in between, or their progress will be overwritten.
The paths are ordinary blocks, so they stay without the mod.

## 3. Use it
Type `/trail` to get the Trail Wand (creative, cheats or operator).

| Do this | To |
|---|---|
| Right-click the ground | add a point (2 or more make a path) |
| Hold right-click on the line, look elsewhere | pull the line into a curve |
| Hold right-click on a point or its yellow marker | move it |
| Scroll while looking at a marker | rounder or sharper bend |
| Left-click a point or marker | remove it |
| Sneak + right-click | open the menu: style, width, bridge, Build path, Undo |

Also: `/trail menu`, `/trail build`, `/trail undo`, `/trail clear`.

## Good to know
- The preview blocks are only visual and not solid. Stay in creative and fly while previewing.
- Red glass means something is in the way; that block is skipped. Drag the line a little.
- Floors of plain stone, dirt, sand or terracotta count as natural ground. Keep paths off them.
- To join a new path onto an old plank or stone one, turn "Go around trees and cliffs" off.
- Undo keeps the last 10 paths, until the world or server closes.
