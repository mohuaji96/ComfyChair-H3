package sh.hnet.comfychair.viewmodel

import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.Job
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import sh.hnet.comfychair.R
import sh.hnet.comfychair.model.PromptComposition
import sh.hnet.comfychair.model.PromptPreset
import sh.hnet.comfychair.model.PromptTemplates
import sh.hnet.comfychair.model.ScreenType
import sh.hnet.comfychair.storage.PromptPresetStorage

/**
 * UI state for prompt preset management.
 */
data class PromptPresetUiState(
    val favorites: List<PromptPreset> = emptyList(),
    val allPresets: List<PromptPreset> = emptyList(),
    val availableTags: Set<String> = emptySet(),
    val searchQuery: String = "",
    val selectedTags: Set<String> = emptySet(),
    val filterFavoritesOnly: Boolean = false,
    val activePresetId: String? = null,
    val showLibrarySideSheet: Boolean = false,
    val showSaveDialog: Boolean = false,
    val editingPreset: PromptPreset? = null,
    val currentPromptForSave: String = "",
    /** Prompts that have prompt templates around their words (see PromptComposition) */
    val compositions: List<PromptComposition> = emptyList()
) {
    /** The saved templates of this screen's library, the ones that wrap the words written. */
    val templates: List<PromptPreset> get() = allPresets.filter { PromptTemplates.isTemplate(it.prompt) }

    /**
     * The templates around [prompt]'s words, or null for a plain prompt. A composition saved for this text holds while
     * the text is its own; an edit elsewhere leaves it behind, as does a prompt baked into plain text.
     */
    fun compositionOf(prompt: String): PromptComposition? {
        val stored = compositions.firstOrNull { it.text == prompt && it.bricks.isNotEmpty() }
            ?: compositions.firstOrNull { it.bricks.isEmpty() && it.original == prompt }
        return PromptComposition.compositionOf(prompt, allPresets, stored)?.takeIf { it.bricks.isNotEmpty() }
    }
}

/**
 * Events emitted by the PromptPresetViewModel.
 */
sealed class PromptPresetEvent {
    data class PresetApplied(val prompt: String) : PromptPresetEvent()
    data class ShowToast(val messageResId: Int) : PromptPresetEvent()
    data object MaxFavoritesReached : PromptPresetEvent()
    data object ResetPrompt : PromptPresetEvent()
    /** A template was edited while around the words written: the prompt with the new text around them */
    data class TemplateEdited(val prompt: String) : PromptPresetEvent()
}

/**
 * ViewModel for managing prompt presets.
 * Each instance handles presets for a specific screen type.
 */
class PromptPresetViewModel : ViewModel() {
    private var storage: PromptPresetStorage? = null
    private var currentScreenType: ScreenType = ScreenType.TEXT_TO_IMAGE

    private val _uiState = MutableStateFlow(PromptPresetUiState())
    val uiState: StateFlow<PromptPresetUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<PromptPresetEvent>()
    val events = _events.asSharedFlow()

    /**
     * Initialize the ViewModel with context and screen type.
     * Must be called before using other methods.
     */
    fun initialize(context: Context, screenType: ScreenType) {
        storage = PromptPresetStorage(context)
        currentScreenType = screenType
        refreshPresets()
        // Writes from elsewhere in the app (a result's details save to any screen's library)
        if (changesJob == null) {
            changesJob = viewModelScope.launch {
                PromptPresetStorage.changes.drop(1).collect { refreshPresets() }
            }
        }
    }

    private var changesJob: Job? = null

    /**
     * Refresh presets from storage.
     * Call this when returning to the screen to catch external changes.
     */
    fun refreshPresets() {
        val storage = storage ?: return
        val newAllPresets = storage.getPresetsForScreen(currentScreenType)
        _uiState.update { state ->
            // Clear activePresetId if the preset no longer exists
            val validActivePresetId = if (state.activePresetId != null &&
                newAllPresets.none { it.id == state.activePresetId }) {
                null
            } else {
                state.activePresetId
            }
            state.copy(
                favorites = storage.getFavoritesForScreen(currentScreenType),
                allPresets = newAllPresets,
                availableTags = storage.getTagsForScreen(currentScreenType),
                activePresetId = validActivePresetId,
                compositions = storage.getCompositions()
            )
        }
    }

    /**
     * Update search query for filtering.
     */
    fun onSearchQueryChange(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    /**
     * Toggle a tag in the filter selection.
     */
    fun onTagToggle(tag: String) {
        _uiState.update { state ->
            val newTags = if (tag in state.selectedTags) {
                state.selectedTags - tag
            } else {
                state.selectedTags + tag
            }
            state.copy(selectedTags = newTags)
        }
    }

    /**
     * Clear all tag filters.
     */
    fun clearTagFilters() {
        _uiState.update { it.copy(selectedTags = emptySet()) }
    }

    /** Lift the tag and favourites filters (the search stays). */
    fun clearFilters() {
        _uiState.update { it.copy(selectedTags = emptySet(), filterFavoritesOnly = false) }
    }

    /**
     * Toggle the favorites-only filter.
     */
    fun onToggleFavoritesFilter() {
        _uiState.update { it.copy(filterFavoritesOnly = !it.filterFavoritesOnly) }
    }

    /**
     * Get presets filtered by current search query, selected tags, and favorites filter.
     */
    fun getFilteredPresets(): List<PromptPreset> {
        val state = _uiState.value
        return state.allPresets.filter { preset ->
            val matchesFavorites = !state.filterFavoritesOnly || preset.isFavorite
            val matchesSearch = state.searchQuery.isEmpty() ||
                preset.name.contains(state.searchQuery, ignoreCase = true) ||
                preset.prompt.contains(state.searchQuery, ignoreCase = true)
            val matchesTags = state.selectedTags.isEmpty() ||
                preset.tags.any { it in state.selectedTags }
            matchesFavorites && matchesSearch && matchesTags
        }
    }

    /**
     * Select and apply a preset.
     * Also dismisses the library side sheet if it was open.
     */
    fun onPresetSelected(presetId: String) {
        val preset = storage?.getPreset(presetId) ?: return
        _uiState.update { state ->
            state.copy(
                activePresetId = presetId,
                showLibrarySideSheet = false,
                searchQuery = "",
                selectedTags = emptySet()
            )
        }
        viewModelScope.launch {
            _events.emit(PromptPresetEvent.PresetApplied(preset.prompt))
        }
    }

    /**
     * Request prompt reset to default.
     * The actual reset is handled by the generation screen's ViewModel.
     */
    fun resetPrompt() {
        _uiState.update { it.copy(activePresetId = null) }
        viewModelScope.launch {
            _events.emit(PromptPresetEvent.ResetPrompt)
        }
    }

    /**
     * Toggle favorite status of a preset.
     */
    fun onToggleFavorite(presetId: String) {
        val success = storage?.toggleFavorite(presetId) ?: return
        if (!success) {
            viewModelScope.launch {
                _events.emit(PromptPresetEvent.MaxFavoritesReached)
            }
        }
        refreshPresets()
    }

    /**
     * Save a new preset or update an existing one.
     */
    fun onSavePreset(name: String, prompt: String, tags: List<String>) {
        val storage = storage ?: return
        val editing = _uiState.value.editingPreset

        if (editing != null) {
            // Update existing preset
            val updated = editing.copy(
                name = name,
                prompt = prompt,
                tags = tags
            )
            storage.updatePreset(updated)
            rewriteTemplate(updated)
        } else {
            // Create new preset
            val preset = PromptPreset.create(
                screenType = currentScreenType,
                name = name,
                prompt = prompt,
                tags = tags
            )
            storage.addPreset(preset)
        }

        _uiState.update { it.copy(showSaveDialog = false, editingPreset = null) }
        refreshPresets()

        viewModelScope.launch {
            _events.emit(PromptPresetEvent.ShowToast(R.string.msg_prompt_preset_saved))
        }
    }

    /** A template edited: the prompts wearing it take its new text, and the screen's prompt is updated where it does. */
    private fun rewriteTemplate(updated: PromptPreset) {
        val storage = storage ?: return
        val before = storage.getCompositions()
        val rewritten = before.map { it.withTemplate(updated) }.filter { it.text.isNotEmpty() }
        if (rewritten == before) return
        storage.saveCompositions(rewritten)
        val changed = rewritten.filter { c -> before.none { it.text == c.text } && c.bricks.any { it.templateId == updated.id } }
        if (changed.isNotEmpty()) {
            viewModelScope.launch {
                changed.forEach { _events.emit(PromptPresetEvent.TemplateEdited(it.text)) }
            }
        }
    }

    /** Templates around the prompt, and keeping them in step with the list and storage. */
    private fun saveComposition(before: PromptComposition?, after: PromptComposition?) {
        val storage = storage ?: return
        val list = storage.getCompositions().filter { it.text != before?.text }.toMutableList()
        if (after != null) list += after
        storage.saveCompositions(list)
        refreshPresets()
    }

    private fun readyComposition(prompt: String): PromptComposition? = _uiState.value.compositionOf(prompt)

    /** Put a template around the prompt's words (the newest outermost). */
    fun onTemplateApplied(templateId: String, currentPrompt: String) {
        val preset = storage?.getPreset(templateId) ?: return
        if (!PromptTemplates.isTemplate(preset.prompt)) return
        val before = readyComposition(currentPrompt)
        val after = (before ?: PromptComposition(currentPrompt, emptyList())).withTop(preset)
        _uiState.update { it.copy(activePresetId = null) }
        saveComposition(before, after)
        viewModelScope.launch { _events.emit(PromptPresetEvent.PresetApplied(after.text)) }
    }

    /** Take the template at [index] off; the words stay, wrapped by the ones outside it. */
    fun onTemplateRemoved(currentPrompt: String, index: Int) {
        val before = readyComposition(currentPrompt) ?: return
        val after = before.without(index)
        _uiState.update { it.copy(activePresetId = null) }
        saveComposition(before, after)
        viewModelScope.launch { _events.emit(PromptPresetEvent.PresetApplied(after.text)) }
    }

    /** Keep the text as it is and let the templates go: plain words from now on. */
    fun onTemplateMerged(currentPrompt: String) {
        val before = readyComposition(currentPrompt) ?: return
        saveComposition(before, before.baked())
    }

    /** The words written inside the templates changed: remember the composition with its new words. */
    fun onCompositionEdited(before: PromptComposition, after: PromptComposition) {
        saveComposition(before, after)
    }

    /** Open the save dialog for a new prompt, from the library. */
    fun showNewPromptDialog() {
        _uiState.update { it.copy(showLibrarySideSheet = false, searchQuery = "", selectedTags = emptySet(), filterFavoritesOnly = false) }
        showSaveDialog("")
    }

    /**
     * Duplicate a preset with a "(n)" suffix where n is the next available number.
     */
    fun onDuplicatePreset(presetId: String) {
        val original = storage?.getPreset(presetId) ?: return
        val existingNames = _uiState.value.allPresets.map { it.name }.toSet()
        val duplicateName = generateUniqueName(original.name, existingNames)

        val duplicate = PromptPreset.create(
            screenType = original.screenType,
            name = duplicateName,
            prompt = original.prompt,
            tags = original.tags
        )
        storage?.addPreset(duplicate)
        refreshPresets()

        viewModelScope.launch {
            _events.emit(PromptPresetEvent.ShowToast(R.string.msg_prompt_preset_duplicated))
        }
    }

    /**
     * Generate a unique name by appending (n) where n is the next available number.
     * The original name is kept intact, e.g. "My Preset (2)" becomes "My Preset (2) (1)".
     */
    private fun generateUniqueName(originalName: String, existingNames: Set<String>): String {
        // Find all numbers already used with this exact base name
        val numberPattern = Regex("""^\Q$originalName\E \((\d+)\)$""")
        val usedNumbers = existingNames.mapNotNull { name ->
            numberPattern.matchEntire(name)?.groupValues?.get(1)?.toIntOrNull()
        }.toSet()

        // Find the next available number starting from 1
        var nextNumber = 1
        while (nextNumber in usedNumbers) {
            nextNumber++
        }

        return "$originalName ($nextNumber)"
    }

    /**
     * Delete a preset.
     */
    fun onDeletePreset(presetId: String) {
        storage?.deletePreset(presetId)
        if (_uiState.value.activePresetId == presetId) {
            _uiState.update { it.copy(activePresetId = null) }
        }
        refreshPresets()

        viewModelScope.launch {
            _events.emit(PromptPresetEvent.ShowToast(R.string.msg_prompt_preset_deleted))
        }
    }

    /**
     * Show the save dialog for creating a new preset.
     */
    fun showSaveDialog(currentPrompt: String) {
        _uiState.update { state ->
            state.copy(
                showSaveDialog = true,
                editingPreset = null,
                currentPromptForSave = currentPrompt
            )
        }
    }

    /**
     * Show the edit dialog for an existing preset.
     */
    fun showEditDialog(presetId: String) {
        val preset = storage?.getPreset(presetId) ?: return
        _uiState.update { state ->
            state.copy(
                showSaveDialog = true,
                editingPreset = preset,
                currentPromptForSave = preset.prompt
            )
        }
    }

    /**
     * Dismiss the save/edit dialog.
     */
    fun dismissSaveDialog() {
        _uiState.update { state ->
            state.copy(
                showSaveDialog = false,
                editingPreset = null,
                currentPromptForSave = ""
            )
        }
    }

    /**
     * Show the prompt library side sheet.
     */
    fun showLibrary() {
        _uiState.update { it.copy(showLibrarySideSheet = true) }
    }

    /**
     * Dismiss the prompt library side sheet.
     */
    fun dismissLibrary() {
        _uiState.update { state ->
            state.copy(
                showLibrarySideSheet = false,
                searchQuery = "",
                selectedTags = emptySet(),
                filterFavoritesOnly = false
            )
        }
    }

    /**
     * Clear the active preset indicator.
     * Called when user modifies the prompt manually.
     */
    fun clearActivePreset() {
        _uiState.update { it.copy(activePresetId = null) }
    }

    /**
     * Puts the marker back without touching the text. Undoing a clear restores the text through
     * the normal path, which drops the marker; restoring it here keeps the next save from storing
     * a second copy of a preset that was never changed.
     */
    fun restoreActivePreset(id: String?) {
        _uiState.update { it.copy(activePresetId = id) }
    }

    /**
     * Check if a name is already taken for the current screen type.
     */
    fun isNameTaken(name: String, excludeId: String? = null): Boolean {
        return storage?.isNameTaken(name, currentScreenType, excludeId) ?: false
    }
}
