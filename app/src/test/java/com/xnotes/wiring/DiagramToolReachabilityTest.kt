package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

/** The Diagram tool is only worth having if a tap path reaches it, so these fail while any link is missing. */
class DiagramToolReachabilityTest {

    @Test fun theToolIsOnTheDefaultBarAndStoredBars() {
        assertTrue(Reachability.mentions("ToolbarLayout.kt", "ToolbarItem.SHAPE, ToolbarItem.DIAGRAM,"))
        assertTrue(Reachability.mentions("ToolbarLayout.kt", "ToolbarItem.DIAGRAM to ToolbarItem.SHAPE"))
    }

    @Test fun theToolbarDrawsItsButtonAndItsBar() {
        assertTrue(Reachability.mentions("Toolbar.kt", "ToolbarItem.INSERT_SPACE, ToolbarItem.DIAGRAM ->"))
        assertTrue(Reachability.mentions("Toolbar.kt", "Tool.DIAGRAM to XnotesIcons.diagram"))
        assertTrue(Reachability.mentions("Toolbar.kt", "if (tool == Tool.DIAGRAM && armed) DiagramBar(editor)"))
        Reachability.assertAllUsed("DiagramBar.kt", "DiagramBar")
    }

    @Test fun theEditorArmsTheShapeEngineWithTheDiagramStyle() {
        assertTrue(Reachability.mentions("Editor.kt", "armDiagram(t)"))
        assertTrue(Reachability.mentions("Editor.kt", "controller.shapeConfig = diagram.toConfig()"))
        Reachability.assertAllUsed("DiagramTool.kt", "DiagramStyle", "DiagramPick", "DiagramTool")
    }

    @Test fun theControllerDispatchesTheToolLikeShapeAndHooksItsExtras() {
        assertTrue(Reachability.mentions("InteractionController.kt", "effectiveTool.shapeLike -> beginShape(content)"))
        assertTrue(Reachability.mentions("InteractionController.kt", "effectiveTool == Tool.DIAGRAM && diagram.pick == DiagramPick.SELECT -> beginSelect(content)"))
        assertTrue(Reachability.mentions("InteractionController.kt", "diagramTap(pi, shapeAnchor)"))
        assertTrue(Reachability.mentions("InteractionController.kt", "diagramPlusPress(content)"))
        assertTrue(Reachability.mentions("InteractionController.kt", "drawDiagramPlus(r)"))
        assertTrue(Reachability.mentions("InteractionController.kt", "diagramSnap(pi,"))
    }

    @Test fun alignAndDistributeAreInTheSelectionMenu() {
        assertTrue(Reachability.mentions("CanvasMenus.kt", "host.alignSelection(how)"))
        assertTrue(Reachability.mentions("Editor.kt", "controller.alignSelection(how)"))
        Reachability.assertAllUsed("DiagramToolGeometry.kt", "DiagramGeometry", "AlignHow", "DiagramSide")
    }

    @Test fun theRoughRendererIsCalledWhereShapesAndConnectorsPaint() {
        assertTrue(Reachability.mentions("ShapeItem.kt", "Rough.apply(clean, sloppiness, roughSeed, strokeWidth)"))
        assertTrue(Reachability.mentions("ConnectorItem.kt", "Rough.apply(clean, sloppiness, roughSeed, strokeWidth)"))
        assertTrue(Reachability.mentions("DocumentCodec.kt", "\"rough_seed\""))
    }
}
