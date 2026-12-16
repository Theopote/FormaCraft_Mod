"""EXPLICIT_TEMPLATE authorization only. Registry checks belong to each executor."""
import re

_TOKEN = re.compile(r"(?:^|\s)preset:([a-z0-9_]+)(?=$|\s|[,，。！？!?;；]|\.(?!\w))")
_DENIED = re.compile(
    r"(?:不要|不许|禁止|禁用|关闭|别(?=用|使用|采用|选|套用|\s*$)|不用|不使用|避免|拒绝|无需|请勿|不得|"
    r"\b(?:no|not|never|don['’]t|do\s+not|avoid|without|disable|skip)\b)"
    r"[^,，。.!?！？;；\n]*$"
)


def requested_preset_id(text: object) -> str | None:
    """Decline ambiguous choices and negated directives within the same clause."""
    if not isinstance(text, str):
        return None
    lowered = text.strip().lower()
    matches = list(_TOKEN.finditer(lowered))
    if len(matches) != 1:
        return None
    token = matches[0]
    if _DENIED.search(lowered[:token.start()]):
        return None
    return token.group(1)
