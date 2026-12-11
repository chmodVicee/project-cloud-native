"""Tests del Lambda authorizer del API Gateway.

El código vive inline en cloudformation.yaml (Code.ZipFile); este test lo extrae
de la plantilla, así se prueba exactamente lo que se despliega.

    python -m unittest deploy/aws/test_jwt_authorizer.py
"""
import base64
import hashlib
import hmac
import json
import os
import textwrap
import time
import unittest
from pathlib import Path

TEMPLATE = Path(__file__).with_name("cloudformation.yaml")
BEGIN, END = "# --- jwt-authorizer:begin ---", "# --- jwt-authorizer:end ---"
SECRET = "x" * 64
ISSUER, AUDIENCE = "pedidos360-users", "pedidos360-api"


def load_authorizer():
    text = TEMPLATE.read_text(encoding="utf-8")
    start = text.rindex("\n", 0, text.index(BEGIN)) + 1
    code = textwrap.dedent(text[start:text.index(END) + len(END)])
    assert len(code) < 4096, "CloudFormation limita Code.ZipFile a 4096 caracteres"
    module = {}
    exec(compile(code, "index.py", "exec"), module)
    return module


def b64(data):
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode("ascii")


def make_token(claims, secret=SECRET, alg="HS512"):
    header = b64(json.dumps({"alg": alg}).encode())
    payload = b64(json.dumps(claims).encode())
    signature = hmac.new(secret.encode(), f"{header}.{payload}".encode(), hashlib.sha512).digest()
    return f"{header}.{payload}.{b64(signature)}"


def valid_claims(**overrides):
    claims = {"sub": "cliente@test.cl", "role": "USER", "iss": ISSUER, "aud": [AUDIENCE],
              "exp": int(time.time()) + 3600}
    claims.update(overrides)
    return claims


class JwtAuthorizerTest(unittest.TestCase):

    @classmethod
    def setUpClass(cls):
        cls.auth = load_authorizer()
        os.environ.update(JWT_SECRET=SECRET, JWT_ISSUER=ISSUER, JWT_AUDIENCE=AUDIENCE)

    def call(self, authorization=None):
        headers = {} if authorization is None else {"authorization": authorization}
        return self.auth["handler"]({"headers": headers, "rawPath": "/api/orders"}, None)

    def test_token_valido_se_acepta_y_pasa_sub_y_rol(self):
        result = self.call("Bearer " + make_token(valid_claims()))
        self.assertTrue(result["isAuthorized"])
        self.assertEqual(result["context"], {"sub": "cliente@test.cl", "role": "USER"})

    def test_audience_como_texto_tambien_se_acepta(self):
        self.assertTrue(self.call("Bearer " + make_token(valid_claims(aud=AUDIENCE)))["isAuthorized"])

    def test_sin_bearer_se_rechaza(self):
        self.assertFalse(self.call("Basic abc")["isAuthorized"])
        self.assertFalse(self.call()["isAuthorized"])

    def test_token_basura_se_rechaza(self):
        self.assertFalse(self.call("Bearer abc.def.ghi")["isAuthorized"])
        self.assertFalse(self.call("Bearer no-es-un-jwt")["isAuthorized"])

    def test_firma_con_otra_clave_se_rechaza(self):
        self.assertFalse(self.call("Bearer " + make_token(valid_claims(), secret="y" * 64))["isAuthorized"])

    def test_payload_alterado_se_rechaza(self):
        header, _, signature = make_token(valid_claims()).split(".")
        forged = b64(json.dumps(valid_claims(role="ADMIN")).encode())
        self.assertFalse(self.call(f"Bearer {header}.{forged}.{signature}")["isAuthorized"])

    def test_token_expirado_se_rechaza(self):
        token = make_token(valid_claims(exp=int(time.time()) - 1))
        self.assertFalse(self.call("Bearer " + token)["isAuthorized"])

    def test_sin_exp_se_rechaza(self):
        claims = valid_claims()
        del claims["exp"]
        self.assertFalse(self.call("Bearer " + make_token(claims))["isAuthorized"])

    def test_issuer_o_audience_ajenos_se_rechazan(self):
        self.assertFalse(self.call("Bearer " + make_token(valid_claims(iss="otro")))["isAuthorized"])
        self.assertFalse(self.call("Bearer " + make_token(valid_claims(aud=["otra-api"])))["isAuthorized"])

    def test_algoritmo_none_o_distinto_se_rechaza(self):
        self.assertFalse(self.call("Bearer " + make_token(valid_claims(), alg="none"))["isAuthorized"])
        self.assertFalse(self.call("Bearer " + make_token(valid_claims(), alg="HS256"))["isAuthorized"])


class ApiGatewayRoutingTest(unittest.TestCase):

    def test_integracion_reenvia_el_path_original(self):
        # Sin overwrite:path, las rutas /api/{proxy+} llegan al ALB como "/" (la SPA).
        self.assertIn('overwrite:path: "$request.path"', TEMPLATE.read_text(encoding="utf-8"))


if __name__ == "__main__":
    unittest.main()
