package app.word.feature.circles

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.designsystem.fluid.Button
import app.word.core.designsystem.fluid.TextButton

/**
 * The App Link target `https://word.cor925.com/j/{cid}/{token}`. Shows who invited the user to which circle (from the
 * invite itself, since a non-member cannot read the circle) and only joins on the button.
 */
@Composable
fun CircleJoinScreen(
    onBack: () -> Unit,
    onOpenCircle: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CircleJoinViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(viewModel) { viewModel.joined.collect { onOpenCircle(it) } }

    CirclesPage("Join a circle", onBack, modifier) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        ) {
            if (!viewModel.available) {
                Heading("Circles isn't available in this build")
                Body("Open this link in the Google Play version of Word, or at word.cor925.com.")
                return@Column
            }
            when (val s = state) {
                JoinState.Loading -> Body("Checking the invite…")
                JoinState.NeedsSignIn -> {
                    Heading("Sign in to join")
                    Body("You've been invited to a circle. Circles needs a Google sign-in; the invite stays valid while you do.")
                    Button(onClick = { viewModel.signIn(context) }, enabled = !busy) { Text(if (busy) "Signing in…" else "Sign in with Google") }
                }
                is JoinState.Ready -> {
                    Heading(if (s.preview.expired) "This invite has expired" else "Join ${s.preview.circleName}?")
                    if (s.preview.expired) Body("Ask ${s.preview.inviterName.ifBlank { "the person who invited you" }} for a new link.")
                    else {
                        Body("${s.preview.inviterName.ifBlank { "Someone" }} invited you to \"${s.preview.circleName}\". Members can see each other's reading progress and prayer requests, as set in the circle.")
                        Button(onClick = viewModel::join, enabled = !busy) { Text(if (busy) "Joining…" else "Join circle") }
                    }
                }
                is JoinState.AlreadyMember -> {
                    Heading("You're already in this circle")
                    Button(onClick = { onOpenCircle(s.circleId) }) { Text("Open circle") }
                }
                JoinState.Invalid -> {
                    Heading("This invite isn't valid")
                    Body("It may have been revoked, or the link is incomplete. Ask for a new one.")
                }
                is JoinState.Failed -> {
                    Heading("Couldn't open the invite")
                    Body(s.message)
                }
            }
            error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            TextButton(onClick = onBack) { Text("Not now") }
        }
    }
}

@Composable private fun Heading(t: String) = Text(t, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
@Composable private fun Body(t: String) = Text(t, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
