import re

with open('requests.http', 'r') as f:
    content = f.read()

# Replace the giant base64 string for WSQ
content = re.sub(r'"probe": "(?:/6D/qAAK[^"]+)"', '"probe": "BASE64_WSQ_AQUI"', content)
content = re.sub(r'"candidate": "(?:/6D/qAAK[^"]+)"', '"candidate": "BASE64_WSQ_AQUI"', content)
content = re.sub(r'"base64": "(?:/6D/qAAK[^"]+)"', '"base64": "BASE64_WSQ_AQUI"', content)

# Replace the giant base64 string for PNG
content = re.sub(r'"base64": "(?:iVBOR[^"]+)"', '"base64": "BASE64_PNG_OU_JPEG"', content)
content = re.sub(r'"COLOQUE_BASE64_PNG_OU_JPEG"', '"BASE64_PNG_OU_JPEG"', content)


# Overwrite requests.http
with open('requests.http', 'w') as f:
    f.write(content)
