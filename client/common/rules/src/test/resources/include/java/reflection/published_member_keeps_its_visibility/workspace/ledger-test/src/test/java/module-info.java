module com.example.ledger.test
{
	requires com.example.ledger;
	requires org.testng;

	exports com.example.ledger.posting.test to org.testng;
}
