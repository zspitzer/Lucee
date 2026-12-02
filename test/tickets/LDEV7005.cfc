component extends="org.lucee.cfml.test.LuceeTestCase" {
	/**
	 * StructImpl.Batch is internal Java API, so this exercises it against the Java object directly rather than
	 * through CFML struct access. Fully-qualified `new java:` everywhere: an `import` alias does not resolve
	 * inside a TestBox `it()` body.
	 *
	 * Type constants as literals, mirroring StructImpl.TYPE_* (4096 = TYPE_KV_LINKED, 2048 = TYPE_KV,
	 * 1 = TYPE_LINKED, which is map-backed).
	 */
	function run( testResults, testBox ) {
		describe( "LDEV-7005 StructImpl.Batch", function() {

			it( title="fast fill publishes on commit", body=function() {
				var sct = new java:lucee.runtime.type.StructImpl( 4096, 4 );
				var batch = sct.batch( 3 );
				batch.put( new java:lucee.runtime.type.KeyImpl( "a" ), 1 );
				batch.put( new java:lucee.runtime.type.KeyImpl( "b" ), 2 );
				batch.put( new java:lucee.runtime.type.KeyImpl( "c" ), 3 );
				batch.commit();
				expect( sct.size() ).toBe( 3 );
				expect( sct.get( "a" ) ).toBe( 1 );
				expect( sct.get( "b" ) ).toBe( 2 );
				expect( sct.get( "c" ) ).toBe( 3 );
			});

			it( title="the hash overload writes the same pair", body=function() {
				var sct = new java:lucee.runtime.type.StructImpl( 4096, 4 );
				var batch = sct.batch( 2 );
				var key = new java:lucee.runtime.type.KeyImpl( "a" );
				batch.put( key, key.hash(), "value" );
				batch.commit();
				expect( sct.size() ).toBe( 1 );
				expect( sct.get( "a" ) ).toBe( "value" );
			});

			it( title="declaration order survives a bulk fill", body=function() {
				var sct = new java:lucee.runtime.type.StructImpl( 4096, 4 );
				var batch = sct.batch( 3 );
				batch.put( new java:lucee.runtime.type.KeyImpl( "first" ), 1 );
				batch.put( new java:lucee.runtime.type.KeyImpl( "second" ), 2 );
				batch.put( new java:lucee.runtime.type.KeyImpl( "third" ), 3 );
				batch.commit();
				expect( sct.keyArray() ).toBeArray();
				expect( sct.keyArray()[1] ).toBe( "first" );
				expect( sct.keyArray()[3] ).toBe( "third" );
			});

			it( title="commitValidated publishes distinct keys", body=function() {
				var sct = new java:lucee.runtime.type.StructImpl( 4096, 8 );
				var batch = sct.batch( 5 );
				for ( var i = 1; i <= 5; i++ ) batch.put( new java:lucee.runtime.type.KeyImpl( "key" & i ), i );
				expect( batch.commitValidated() ).toBeTrue();
				expect( sct.size() ).toBe( 5 );
			});

			it( title="commitValidated discards a duplicate and leaves the struct empty", body=function() {
				var sct = new java:lucee.runtime.type.StructImpl( 4096, 8 );
				var batch = sct.batch( 3 );
				batch.put( new java:lucee.runtime.type.KeyImpl( "a" ), 1 );
				batch.put( new java:lucee.runtime.type.KeyImpl( "b" ), 2 );
				batch.put( new java:lucee.runtime.type.KeyImpl( "a" ), 3 );
				expect( batch.commitValidated() ).toBeFalse();
				expect( sct.size() ).toBe( 0 );
			});

			it( title="a discarded fill rebuilds in place through setEL", body=function() {
				var sct = new java:lucee.runtime.type.StructImpl( 4096, 8 );
				var batch = sct.batch( 3 );
				batch.put( new java:lucee.runtime.type.KeyImpl( "a" ), 1 );
				batch.put( new java:lucee.runtime.type.KeyImpl( "b" ), 2 );
				batch.put( new java:lucee.runtime.type.KeyImpl( "a" ), 3 );
				batch.commitValidated();

				// the whole point of the unwind: the same struct is usable again without a resize
				sct.setEL( "a", 1 );
				sct.setEL( "b", 2 );
				sct.setEL( "c", 3 );
				expect( sct.size() ).toBe( 3 );
				expect( sct.get( "c" ) ).toBe( 3 );
			});

			it( title="a discarded batch cannot be written again", body=function() {
				var sct = new java:lucee.runtime.type.StructImpl( 4096, 4 );
				var batch = sct.batch( 2 );
				batch.put( new java:lucee.runtime.type.KeyImpl( "a" ), 1 );
				batch.put( new java:lucee.runtime.type.KeyImpl( "a" ), 2 );
				batch.commitValidated();
				var thrown = false;
				try {
					batch.put( new java:lucee.runtime.type.KeyImpl( "b" ), 3 );
				} catch ( any e ) {
					thrown = true;
				}
				expect( thrown ).toBeTrue();
				expect( sct.size() ).toBe( 0 );
			});

			it( title="commit is idempotent and never re-publishes", body=function() {
				var sct = new java:lucee.runtime.type.StructImpl( 4096, 4 );
				var batch = sct.batch( 2 );
				batch.put( new java:lucee.runtime.type.KeyImpl( "a" ), 1 );
				batch.put( new java:lucee.runtime.type.KeyImpl( "b" ), 2 );
				batch.commit();
				batch.commit();
				batch.close();
				expect( sct.size() ).toBe( 2 );
			});

			it( title="a blind commit publishes a duplicate fill, and validation never runs after it", body=function() {
				var sct = new java:lucee.runtime.type.StructImpl( 4096, 4 );
				var batch = sct.batch( 2 );
				batch.put( new java:lucee.runtime.type.KeyImpl( "a" ), 1 );
				batch.put( new java:lucee.runtime.type.KeyImpl( "a" ), 2 );
				batch.commit();

				// commit() is blind by contract, so a duplicate publishes as written and the first value wins.
				// commitValidated() is what refuses it; commit() only asserts the promise under -ea.
				expect( sct.size() ).toBe( 2 );
				expect( sct.get( "a" ) ).toBe( 1 );

				// whichever commit fires first wins, so validation after a commit is a no-op
				expect( batch.commitValidated() ).toBeTrue();
				expect( sct.size() ).toBe( 2 );
			});

			it( title="a map-backed struct degrades instead of throwing", body=function() {
				var sct = new java:lucee.runtime.type.StructImpl( 1, 4 );
				var batch = sct.batch( 3 );
				expect( batch ).notToBeNull();
				batch.put( new java:lucee.runtime.type.KeyImpl( "a" ), 1 );
				batch.put( new java:lucee.runtime.type.KeyImpl( "b" ), 2 );
				batch.commit();
				expect( sct.size() ).toBe( 2 );
				expect( sct.get( "b" ) ).toBe( 2 );
			});

			it( title="a validated commit on a degraded struct reports success", body=function() {
				var sct = new java:lucee.runtime.type.StructImpl( 1, 4 );
				var batch = sct.batch( 2 );
				batch.put( new java:lucee.runtime.type.KeyImpl( "a" ), 1 );
				batch.put( new java:lucee.runtime.type.KeyImpl( "b" ), 2 );
				expect( batch.commitValidated() ).toBeTrue();
				expect( sct.size() ).toBe( 2 );
			});

			it( title="a post-commit put throws in fallback mode too", body=function() {
				var sct = new java:lucee.runtime.type.StructImpl( 1, 4 );
				var batch = sct.batch( 2 );
				batch.put( new java:lucee.runtime.type.KeyImpl( "a" ), 1 );
				batch.commit();
				var thrown = false;
				try {
					batch.put( new java:lucee.runtime.type.KeyImpl( "b" ), 2 );
				} catch ( any e ) {
					thrown = true;
				}
				expect( thrown ).toBeTrue();
				expect( sct.size() ).toBe( 1 );
			});

			it( title="a synced struct takes the fallback path", body=function() {
				var sct = new java:lucee.runtime.type.StructImpl( 2048, 4 );
				sct.makeSynchronized();
				var batch = sct.batch( 2 );
				batch.put( new java:lucee.runtime.type.KeyImpl( "a" ), 1 );
				batch.put( new java:lucee.runtime.type.KeyImpl( "b" ), 2 );
				expect( batch.commitValidated() ).toBeTrue();
				expect( sct.size() ).toBe( 2 );
			});

			it( title="two structs fill independently through separate batches", body=function() {
				var first = new java:lucee.runtime.type.StructImpl( 4096, 8 );
				var second = new java:lucee.runtime.type.StructImpl( 4096, 8 );

				var batch = first.batch( 2 );
				batch.put( new java:lucee.runtime.type.KeyImpl( "a" ), 1 );
				batch.commit();

				// separate holders: a batch taken by one struct must not write into the other
				var again = second.batch( 2 );
				again.put( new java:lucee.runtime.type.KeyImpl( "x" ), 1 );
				again.put( new java:lucee.runtime.type.KeyImpl( "y" ), 2 );
				again.commit();

				expect( second.size() ).toBe( 2 );
				expect( second.get( "y" ) ).toBe( 2 );
				expect( first.size() ).toBe( 1 );
			});

			it( title="a batch on a populated struct degrades and keeps what was there", body=function() {
				var sct = new java:lucee.runtime.type.StructImpl( 4096, 2 );
				sct.setEL( "grow1", 1 );
				sct.setEL( "grow2", 2 );
				sct.setEL( "grow3", 3 );
				sct.setEL( "grow4", 4 );
				var batch = sct.batch( 8 );
				batch.put( new java:lucee.runtime.type.KeyImpl( "a" ), 1 );
				batch.put( new java:lucee.runtime.type.KeyImpl( "b" ), 2 );
				expect( batch.commitValidated() ).toBeTrue();

				// the fast path refuses a populated holder, so this fill degrades to setEL and loses nothing
				expect( sct.size() ).toBe( 6 );
				expect( sct.get( "a" ) ).toBe( 1 );
				expect( sct.get( "grow4" ) ).toBe( 4 );
			});
		});
	}
}
