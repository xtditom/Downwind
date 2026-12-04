"""Result assembly adapter for the pinned yt-dlp QuickJS provider."""

from yt_dlp.extractor.youtube.jsc._builtin.quickjs import QuickJSJCP
from yt_dlp.extractor.youtube.jsc.provider import JsChallengeProviderError


class CompactQuickJSJCP(QuickJSJCP):
    def _construct_stdin(self, player, preprocessed, requests, /):
        source = super()._construct_stdin(player, preprocessed, requests)
        if preprocessed:
            return source
        # This member ends the pinned provider's JSON argument. Keep upstream assembly,
        # required preprocessing, and response handling. The provider's cache is disabled.
        before, marker, after = source.rpartition('"output_preprocessed": true})));')
        if self._ENABLE_PREPROCESSED_PLAYER_CACHE or not marker or after.strip():
            raise JsChallengeProviderError("Unexpected EJS output configuration")
        return before + '"output_preprocessed": false})));' + after
