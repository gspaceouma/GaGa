package app.gagachat.feature.settings.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AlternateEmail
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.gagachat.core.ui.component.GagaAvatarPicker
import app.gagachat.core.ui.component.GagaLoading
import app.gagachat.core.ui.component.GagaPrimaryButton
import app.gagachat.core.ui.component.GagaScaffold
import app.gagachat.core.ui.component.GagaTextField
import app.gagachat.core.ui.theme.GagaDimens

/**
 * "Edit profile" settings screen (Master Spec §C). Lets the signed-in user
 * update their display name, username, bio and avatar, persisting to the
 * `users` table and refreshing the local cache so every surface updates.
 */
@Composable
fun EditProfileScreen(
    onBack: () -> Unit,
    onSaved: () -> Unit,
    viewModel: EditProfileViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    GagaScaffold(title = "Edit profile", onBack = onBack) { padding ->
        if (state.isLoading) {
            GagaLoading(modifier = Modifier.fillMaxSize().padding(padding))
            return@GagaScaffold
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(GagaDimens.space16),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            GagaAvatarPicker(
                imageUrl = state.avatarUrl.ifBlank { null },
                name = state.displayName,
                isUploading = state.isUploadingAvatar,
                onImagePicked = viewModel::onAvatarPicked,
                size = GagaDimens.avatarXLarge,
            )
            Spacer(Modifier.height(GagaDimens.space16))

            GagaTextField(
                value = state.displayName,
                onValueChange = viewModel::onDisplayNameChange,
                label = "Display name",
                leadingIcon = Icons.Outlined.Badge,
                imeAction = ImeAction.Next,
            )
            Spacer(Modifier.height(GagaDimens.space12))
            GagaTextField(
                value = state.username,
                onValueChange = viewModel::onUsernameChange,
                label = "Username",
                leadingIcon = Icons.Outlined.AlternateEmail,
                imeAction = ImeAction.Next,
                isError = state.usernameAvailable == false,
                errorText = when {
                    state.isCheckingUsername -> "Checking availability…"
                    state.usernameAvailable == false -> "That username is already taken"
                    else -> null
                },
            )
            if (state.usernameAvailable == true && !state.isCheckingUsername) {
                Spacer(Modifier.height(GagaDimens.space4))
                Text(
                    text = "✓ @${state.username} is available",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(GagaDimens.space12))
            GagaTextField(
                value = state.bio,
                onValueChange = viewModel::onBioChange,
                label = "Bio",
                singleLine = false,
                imeAction = ImeAction.Default,
            )
            Spacer(Modifier.height(GagaDimens.space12))
            GagaTextField(
                value = state.statusMessage,
                onValueChange = viewModel::onStatusMessageChange,
                label = "Status",
                leadingIcon = Icons.Outlined.Info,
                imeAction = ImeAction.Next,
            )
            Spacer(Modifier.height(GagaDimens.space12))
            GagaTextField(
                value = state.website,
                onValueChange = viewModel::onWebsiteChange,
                label = "Website",
                leadingIcon = Icons.Outlined.Link,
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Done,
            )
            if (state.error != null) {
                Spacer(Modifier.height(GagaDimens.space12))
                Text(
                    text = state.error.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Spacer(Modifier.height(GagaDimens.space24))
            GagaPrimaryButton(
                text = "Save changes",
                onClick = { viewModel.save(onSaved) },
                loading = state.isSaving,
                enabled = state.displayName.isNotBlank(),
            )
            Spacer(Modifier.height(GagaDimens.space8))
            Column(verticalArrangement = Arrangement.Center) {
                Text(
                    text = "Your name and photo are visible to people you chat with.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
