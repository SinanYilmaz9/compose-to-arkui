package com.composearkui.ir

import kotlinx.serialization.Serializable

@Serializable
data class IRComponent(
    val type: ComponentType,
    val props: Map<String, IRValue> = emptyMap(),
    val modifiers: List<IRModifier> = emptyList(),
    val children: List<IRComponent> = emptyList(),
    val stateBindings: List<IRStateBinding> = emptyList(),
    val eventHandlers: List<IREventHandler> = emptyList(),
    val rawCompose: String? = null,
    val customName: String? = null
)

@Serializable
enum class ComponentType {
    COLUMN, ROW, BOX, SPACER, SCAFFOLD, SURFACE,
    TEXT, BUTTON, IMAGE, ICON, DIVIDER,
    TEXT_FIELD, OUTLINED_TEXT_FIELD,
    CHECKBOX, SWITCH, SLIDER, RADIO_BUTTON,
    NAV_HOST, NAV_DESTINATION, TOP_APP_BAR, BOTTOM_NAV_BAR, BOTTOM_NAV_ITEM,
    LAZY_COLUMN, LAZY_ROW, LAZY_VERTICAL_GRID,
    ALERT_DIALOG, BOTTOM_SHEET,
    CARD, ELEVATED_CARD,
    CIRCULAR_PROGRESS, LINEAR_PROGRESS,
    IF_BLOCK, WHEN_BLOCK,
    UNKNOWN
}

@Serializable
sealed class IRValue {
    @Serializable data class StringVal(val value: String) : IRValue()
    @Serializable data class IntVal(val value: Int) : IRValue()
    @Serializable data class FloatVal(val value: Float) : IRValue()
    @Serializable data class BoolVal(val value: Boolean) : IRValue()
    @Serializable data class DpVal(val value: Float) : IRValue()
    @Serializable data class ColorVal(val hex: String) : IRValue()
    @Serializable data class ExprVal(val expr: String) : IRValue()
    @Serializable data class LambdaVal(val body: String) : IRValue()
}

@Serializable
data class IRModifier(
    val name: String,
    val rawArgs: String = ""
)

@Serializable
data class IRStateBinding(
    val name: String,
    val type: String,
    val initialValue: String,
    val kind: StateKind
)

@Serializable
enum class StateKind { REMEMBER_MUTABLE, STATE_FLOW, DERIVED, BINDING }

@Serializable
data class IREventHandler(val event: EventType, val handlerBody: String)

@Serializable
enum class EventType { ON_CLICK, ON_VALUE_CHANGE, ON_SUBMIT, ON_LONG_CLICK, ON_FOCUS, ON_BLUR, UNKNOWN }

@Serializable
data class IRFile(
    val fileName: String,
    val imports: List<String> = emptyList(),
    val stateDeclarations: List<IRStateBinding> = emptyList(),
    val rootComponent: IRComponent,
    val navigationRoutes: List<IRRoute> = emptyList()
)

@Serializable
data class IRRoute(
    val route: String,
    val composableName: String,
    val arguments: List<String> = emptyList()
)