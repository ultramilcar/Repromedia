#!/usr/bin/env python3
"""Obtiene la firma de Repromedia para Android a partir del secreto FIRMA.

La misma frase produce siempre la misma clave y el mismo certificado, así que toda versión nueva
se instala encima de la anterior. La frase vive solo en los secretos del repositorio.
Uso: FIRMA=... KS_PASS=... firma.py salida.p12
"""
import datetime
import hashlib
import os
import sys

from cryptography import x509
from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives.serialization import BestAvailableEncryption, pkcs12
from cryptography.x509.oid import NameOID

ORDEN = 0xFFFFFFFF00000000FFFFFFFFFFFFFFFFBCE6FAADA7179E84F3B9CAC2FC632551

frase = os.environ.get("FIRMA", "").strip()
if len(frase) < 20:
    sys.exit("::error::Falta el secreto FIRMA o tiene menos de 20 caracteres.")

semilla = hashlib.scrypt(frase.encode("utf-8"), salt=b"Repromedia/firma/v1", n=2**18, r=8, p=2,
                         maxmem=2**30, dklen=48)
clave = ec.derive_private_key(int.from_bytes(semilla, "big") % (ORDEN - 1) + 1, ec.SECP256R1())
nombre = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, "Repromedia")])
cert = (
    x509.CertificateBuilder()
    .subject_name(nombre)
    .issuer_name(nombre)
    .public_key(clave.public_key())
    .serial_number(1)
    .not_valid_before(datetime.datetime(2026, 1, 1))
    .not_valid_after(datetime.datetime(2076, 1, 1))
    .sign(clave, hashes.SHA256(), ecdsa_deterministic=True)
)
with open(sys.argv[1], "wb") as f:
    f.write(pkcs12.serialize_key_and_certificates(
        b"repromedia", clave, cert, None, BestAvailableEncryption(os.environ["KS_PASS"].encode())))
print("Certificado SHA-256:", cert.fingerprint(hashes.SHA256()).hex())
