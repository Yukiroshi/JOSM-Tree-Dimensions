# TreeDimensions

TreeDimensions is a JOSM plugin that displays and edits tree crown diameter and
trunk circumference as ground-distance circles.

https://github.com/user-attachments/assets/68e480f3-ffd0-44c4-b9f5-4e04eea7d7af

## Use

1. Show the overlay using **Tools > Toggle tree measurements** or the
   **Tree measurements** sidebar panel.
2. Activate the **Tree measurement editor** from the left map-mode toolbar, or
   use **Toggle tree measurement editor** in the Tools menu and assign it a
   keyboard shortcut in **Preferences > Keyboard Shortcuts**. No tree selection
   is required.
3. Editing does not start just by hovering. Click near a tree
   (`natural=tree`) to begin; the nearest tree within 20
   screen pixels is targeted. Move to the desired radius and click again to
   apply, or drag from the tree center and release to apply. Drag an existing
   circle edge to resize it, including circles on unselected trees.
4. Choose **Crown** or **Trunk** in the **Measure** selector, or use the single
   **Toggle tree measurement type** Tools-menu action to switch between them.
   Its menu icon and the selector icons reflect the selected type. The Auto,
   overlay, and editor Tools-menu entries, plus the sidebar's Editor and Auto
   controls, use the normal tree icon; the sidebar title uses the BDOT tree
   icon. Assign a shortcut for it in **Preferences > Keyboard Shortcuts**.
   When the editor is active, the lower-left status bar indicates the selected
   type with a broadleaved-tree or stump icon.
5. **Auto** is enabled by default and can be toggled in the sidebar or the
   **Tools** menu; its setting is remembered. With Auto enabled, center-based
   edits choose the missing measurement when only one exists. When no
   measurement exists or both exist, the selected type is used. Disable Auto
   to always use the selected type for center-based edits. Dragging a circle
   edge always edits that specific circle.
   **Escape**, **Previous tool**, or the editor shortcut exits the editor.

Values are written as unitless metres, rounded to the selected precision, and are undoable via
JOSM's undo/redo history with concise descriptions such as
`Set diameter_crown=4.2 for node 'Oak'`. `diameter_crown=*` is a diameter (the
drawn radius is half its value); `circumference=*` is converted to a circle
radius using `circumference / (2 * pi)`. Existing values that include a metre
unit suffix are also understood. Circles are antialiased and centered on the
node's precise map position; map projection can make ground-distance circles
appear elliptical.

## Appearance settings

The compact, non-scrollable **Edit** and **Appearance** tabs provide map
controls and persistent options for measurement precision (0, 1, or 2 decimal
places), crown and circumference colors, fill opacity (0 for outline only, 100
for fully opaque), outline width, circle detail (6–96 points), a minimum
display zoom (default 16), and value labels for selected or edited trees.
Higher minimum zoom values hide circles until the map is zoomed in further;
circles smaller than 4 screen pixels are also hidden until they become visible
at a closer zoom. Labels are centered
above the crown circle and below the circumference circle. Use **Reset** to
restore appearance defaults. Existing measurements display their stored value
at full precision; the precision setting applies to values being edited and
saved. The plugin also remembers the selected measurement type, overlay
visibility, selected sidebar tab, Auto setting, and appearance options between
JOSM sessions. Active editing is intentionally not restored on startup.

## Build

Requirements:

- JDK 17 or newer
- Apache Ant or other
- `lib\josm-tested.jar`, matching the JOSM API revision you are targeting

If you need the JOSM API JAR, download the tested build into the `lib` folder
from PowerShell at the repository root:

```powershell
Invoke-WebRequest `
  -Uri "https://josm.openstreetmap.de/download/josm-tested.jar" `
  -OutFile "lib\josm-tested.jar"
```

then build from root directory:

```powershell
ant clean dist
```

The installable plugin is created at `dist\TreeDimensions.jar`. If Ant is not
on `PATH`, install Apache Ant or use its full path to `ant.bat`.

## Installation

To install a local build, close JOSM and copy `dist\TreeDimensions.jar` into
your JOSM `plugins` directory. The default Windows directory is
`%APPDATA%\JOSM\plugins`. Start JOSM and enable **TreeDimensions** under
**Edit > Preferences > Plugins** if it is not already enabled.
